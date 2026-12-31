#!/usr/bin/env python3
"""Writes app/src/main/assets/catalog.json from pinned Hugging Face revisions. Run after changing a revision."""

import json
import struct
import urllib.request
import zlib
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "app/src/main/assets/catalog.json"
TINYASR = ("TelegramMessenger/TinyASR", "0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239", "models")
QWEN = ("litert-community/Qwen3.5-0.8B", "c35e1d1b0a855f085b3ddd970061b0a409293c47", "")
QWEN_FILE = "Qwen3.5-0.8B_mixed48_h1024.litertlm"
FIRST = ["en-ru-uk", "ko"]
# Extra spellings and dialect groups that cannot be named clearly in a language list.
SKIP = {"hi-Deva", "mr-Deva", "ja-Hira", "ja-Kana", "uz-Latin-Russian", "ar-Levantine", "ar-Gulf"}


def files(repo, revision, folder):
    url = f"https://huggingface.co/api/models/{repo}/tree/{revision}/{folder}"
    listing = json.load(urllib.request.urlopen(url))
    return {
        Path(item["path"]).name: {
            "name": Path(item["path"]).name.removesuffix(".gz"),
            "url": f"https://huggingface.co/{repo}/resolve/{revision}/{item['path']}",
            "size": item["lfs"]["size"],
            "sha256": item["lfs"]["oid"],
        }
        for item in listing
        if "lfs" in item
    }


def languages(pack, url):
    """The codes TinyASR accepts for a pack, read from the start of its file; the pack's namesake comes first."""
    request = urllib.request.Request(url, headers={"Range": "bytes=0-65535"})
    data = zlib.decompressobj(31).decompress(urllib.request.urlopen(request).read())
    at = 4

    def number():
        nonlocal at
        at += 4
        return struct.unpack_from("<I", data, at - 4)[0]

    def text():
        nonlocal at
        size = struct.unpack_from("<H", data, at)[0]
        at += 2 + size
        return data[at - size : at].decode("utf-8")

    for _ in range(number()):
        text(), number()
    settings = {text(): text() for _ in range(number())}
    codes = [settings[f"lang.{i}"] for i in range(256) if f"lang.{i}" in settings]
    codes = [c for c in codes if c not in SKIP]
    main = pack.split("-")[0]
    return sorted(codes, key=lambda c: c.replace("_", "-").split("-")[0] != main)


def main():
    asr = files(*TINYASR)
    packs = [name.removesuffix(".tzf.gz") for name in asr if name.endswith(".tzf.gz")]
    packs.sort(key=lambda p: (FIRST.index(p) if p in FIRST else len(FIRST), p))
    catalog = {
        "common": [asr["silero_vad.onnx.gz"], asr["tinypar.tpar.gz"]],
        "detector": asr["tinylid.bin.gz"],
        "light": files(*QWEN)[QWEN_FILE],
        "packs": [{"id": p, "languages": languages(p, asr[f"{p}.tzf.gz"]["url"]), "file": asr[f"{p}.tzf.gz"]} for p in packs],
    }
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(catalog, indent=1, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")
    print(f"{len(packs)} packs written to {OUT}")


if __name__ == "__main__":
    main()
