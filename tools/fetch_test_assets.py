#!/usr/bin/env python3
"""Downloads the pinned models and a few FLEURS clips used by the device tests. Nothing is committed."""

import gzip
import hashlib
import shutil
import struct
import tarfile
import urllib.request
from pathlib import Path

ASSETS = Path(__file__).resolve().parent.parent / "asr/src/androidTest/assets"
TINYASR = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/"
FLEURS = "https://huggingface.co/datasets/google/fleurs/resolve/70bb2e84b976b7e960aa89f1c648e09c59f894dd/data/"
MODELS = {
    "en-ru-uk.tzf.gz": "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53",
    "ko.tzf.gz": "90628502ceb88b0d06f7d47a0d01f2a2c5be7ff5df940050c8a58837396a24f0",
    "silero_vad.onnx.gz": "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13",
    "tinypar.tpar.gz": "cc84c450dd4e4fd84932e09f1e4154cced22ce2026a2e949d26ceeca072a4d50",
}


def fetch_models():
    out = ASSETS / "models"
    out.mkdir(parents=True, exist_ok=True)
    for name, sha256 in MODELS.items():
        data = urllib.request.urlopen(TINYASR + name).read()
        actual = hashlib.sha256(data).hexdigest()
        if actual != sha256:
            raise SystemExit(f"{name}: SHA-256 {actual} does not match {sha256}")
        (out / name.removesuffix(".gz")).write_bytes(gzip.decompress(data))


def pcm16_wav(wav: bytes) -> bytes:
    """Rewrites a 16 kHz mono WAV (PCM16 or float32) as plain PCM16 with a 44-byte header."""
    offset, fmt, data = 12, None, None
    while offset + 8 <= len(wav):
        chunk, size = wav[offset : offset + 4], struct.unpack_from("<I", wav, offset + 4)[0]
        body = wav[offset + 8 : offset + 8 + size]
        if chunk == b"fmt ":
            fmt = struct.unpack_from("<HHIIHH", body)
        elif chunk == b"data":
            data = body
        offset += 8 + size + size % 2
    kind, channels, rate, _, _, bits = fmt
    if channels != 1 or rate != 16000:
        raise SystemExit(f"unexpected audio format: {channels} channels at {rate} Hz")
    if bits == 32 and kind in (3, 0xFFFE):
        samples = struct.unpack(f"<{len(data) // 4}f", data)
        data = struct.pack(f"<{len(samples)}h", *(max(-32768, min(32767, round(s * 32767))) for s in samples))
    elif bits != 16:
        raise SystemExit(f"unexpected sample size: {bits} bits")
    header = struct.pack(
        "<4sI4s4sIHHIIHH4sI",
        b"RIFF", 36 + len(data), b"WAVE", b"fmt ", 16, 1, 1, 16000, 32000, 2, 16, b"data", len(data),
    )
    return header + data


def fetch_clips(language: str, count: int, out: Path = ASSETS / "clips", max_seconds: int = 15):
    """Takes the first `count` distinct test sentences no longer than `max_seconds`."""
    out.mkdir(parents=True, exist_ok=True)
    table = urllib.request.urlopen(f"{FLEURS}{language}/test.tsv").read().decode("utf-8")
    wanted, seen = {}, set()
    for line in table.splitlines():
        sentence_id, filename, transcript, _, _, samples, *_ = line.split("\t")
        if len(wanted) < count and sentence_id not in seen and int(samples) <= max_seconds * 16000:
            seen.add(sentence_id)
            wanted[filename] = (f"{language}_{len(wanted)}", transcript)
    with urllib.request.urlopen(f"{FLEURS}{language}/audio/test.tar.gz") as response:
        with tarfile.open(fileobj=response, mode="r|gz") as archive:
            for member in archive:
                entry = wanted.pop(Path(member.name).name, None)
                if entry:
                    name, transcript = entry
                    (out / f"{name}.wav").write_bytes(pcm16_wav(archive.extractfile(member).read()))
                    (out / f"{name}.txt").write_text(transcript, encoding="utf-8")
                if not wanted:
                    break
    if wanted:
        raise SystemExit(f"{language}: {len(wanted)} clips were not found in the archive")


if __name__ == "__main__":
    fetch_models()
    for code in ("en_us", "ko_kr"):
        fetch_clips(code, 2)
    shutil.copytree(ASSETS / "clips", ASSETS.parents[3] / "app/src/androidTest/assets/clips", dirs_exist_ok=True)
