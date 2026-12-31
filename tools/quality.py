#!/usr/bin/env python3
"""Accuracy, speed and memory baseline on FLEURS, run by the `quality` workflow on an ARM machine.

Builds the vendored TinyASR as a shared library and runs the same file pass the app uses.
"""

import array
import ctypes
import json
import math
import os
import random
import resource
import subprocess
import sys
import time
import unicodedata
from pathlib import Path

from fetch_test_assets import ASSETS, fetch_clips, fetch_models

ROOT = Path(__file__).resolve().parent.parent
WORK = ROOT / "build/quality"
CLIPS = 100
# name, FLEURS code, model pack, TinyASR language, unit, pass limit on clean audio
LANGUAGES = [
    ("English", "en_us", "en-ru-uk", "en", "word", 0.10),
    ("Korean", "ko_kr", "ko", "ko", "character", 0.08),
]


def build_library() -> ctypes.CDLL:
    target = WORK / "rust"
    subprocess.run(
        ["cargo", "rustc", "--release", "--features", "c-api", "--lib", "--crate-type", "cdylib",
         "--target-dir", str(target)],
        cwd=ROOT / "asr/native/tinyasr", check=True,
    )
    lib = ctypes.CDLL(str(target / "release/libtinyasr.so"))
    handle, text, size, u32 = ctypes.c_void_p, ctypes.c_char_p, ctypes.c_size_t, ctypes.c_uint32
    for name, result, arguments in [
        ("tinyasr_load_file", handle, [text, text, text, size]),
        ("tinyasr_set_para_file", ctypes.c_int, [handle, text, text, size]),
        ("tinyasr_set_threads", None, [handle, u32]),
        ("tinyasr_free", None, [handle]),
        ("tinyasr_file_new", handle, [handle, text, u32, text, size]),
        ("tinyasr_file_push", None, [handle, ctypes.POINTER(ctypes.c_float), size]),
        ("tinyasr_file_finish", None, [handle]),
        ("tinyasr_file_next", text, [handle]),
        ("tinyasr_file_free", None, [handle]),
    ]:
        function = getattr(lib, name)
        function.restype, function.argtypes = result, arguments
    return lib


def transcribe(lib, model, language: str, samples: array.array) -> str:
    error = ctypes.create_string_buffer(256)
    session = lib.tinyasr_file_new(model, language.encode(), 0, error, len(error))
    if not session:
        raise SystemExit(error.value.decode())
    words = []

    def drain():
        while (piece := lib.tinyasr_file_next(session)) is not None:
            words.extend(json.loads(piece.decode("utf-8")))

    buffer = (ctypes.c_float * len(samples)).from_buffer(samples)
    lib.tinyasr_file_push(session, buffer, len(samples))
    drain()
    lib.tinyasr_file_finish(session)
    drain()
    lib.tinyasr_file_free(session)
    return "".join(("" if i == 0 or w.get("join") else " ") + w["text"] for i, w in enumerate(words))


def units(text: str, unit: str) -> list:
    """Lowercase, without punctuation or symbols; Korean is compared by character, ignoring spacing."""
    clean = "".join(c for c in unicodedata.normalize("NFC", text.lower()) if unicodedata.category(c)[0] not in "PS")
    return list("".join(clean.split())) if unit == "character" else clean.split()


def edits(expected: list, actual: list) -> int:
    row = list(range(len(actual) + 1))
    for i, a in enumerate(expected, 1):
        previous, row[0] = row[0], i
        for j, b in enumerate(actual, 1):
            previous, row[j] = row[j], min(row[j] + 1, row[j - 1] + 1, previous + (a != b))
    return row[-1]


def load_clip(path: Path) -> array.array:
    pcm = array.array("h", path.read_bytes()[44:])
    return array.array("f", (s / 32768 for s in pcm))


def add_noise(samples: array.array, snr_db: float, seed: int) -> array.array:
    """White noise at the given signal-to-noise ratio; seeded so runs are comparable."""
    power = sum(s * s for s in samples) / len(samples)
    deviation = math.sqrt(power / 10 ** (snr_db / 10))
    noise = random.Random(seed)
    return array.array("f", (max(-1.0, min(1.0, s + noise.gauss(0, deviation))) for s in samples))


def main():
    fetch_models()
    lib = build_library()
    threads = min(4, os.cpu_count() or 1)
    report = [f"| Language | Audio | Error rate | Speed | ({CLIPS} FLEURS clips, {threads} threads)", "|---|---|---|---|"]
    failures = []
    for name, fleurs, pack, language, unit, limit in LANGUAGES:
        clips = WORK / "clips" / fleurs
        fetch_clips(fleurs, CLIPS, out=clips)
        error = ctypes.create_string_buffer(256)
        models = ASSETS / "models"
        model = lib.tinyasr_load_file(
            str(models / f"{pack}.tzf").encode(), str(models / "silero_vad.onnx").encode(), error, len(error))
        if not model or not lib.tinyasr_set_para_file(model, str(models / "tinypar.tpar").encode(), error, len(error)):
            raise SystemExit(error.value.decode())
        lib.tinyasr_set_threads(model, threads)
        for condition, snr in [("clean", None), ("noise 10 dB", 10), ("noise 5 dB", 5)]:
            wrong = total = 0
            audio = spent = 0.0
            for index in range(CLIPS):
                samples = load_clip(clips / f"{fleurs}_{index}.wav")
                if snr is not None:
                    samples = add_noise(samples, snr, index)
                reference = units((clips / f"{fleurs}_{index}.txt").read_text(encoding="utf-8"), unit)
                started = time.perf_counter()
                text = transcribe(lib, model, language, samples)
                spent += time.perf_counter() - started
                audio += len(samples) / 16000
                wrong += edits(reference, units(text, unit))
                total += len(reference)
            rate = wrong / total
            report.append(f"| {name} | {condition} | {rate:.1%} {unit} | {audio / spent:.0f}x real time |")
            print(report[-1], flush=True)
            if snr is None and rate > limit:
                failures.append(f"{name}: {rate:.1%} is above the {limit:.0%} limit")
        lib.tinyasr_free(model)
    peak = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024
    report.append(f"\nPeak memory of the whole run (including Python): {peak:.0f} MiB")
    summary = "\n".join(report)
    print(summary)
    if target := os.environ.get("GITHUB_STEP_SUMMARY"):
        Path(target).write_text(summary + "\n", encoding="utf-8")
    if failures:
        sys.exit("\n".join(failures))


if __name__ == "__main__":
    main()
