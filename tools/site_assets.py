#!/usr/bin/env python3
"""Turns what SiteAssetsTest and ScreenshotTest produced into the website's files.

Usage: site_assets.py DIR, where DIR is the emulator run's downloaded `screenshots` artifact. Needs Pillow.
"""

import json
import shutil
import sys
from pathlib import Path

from PIL import Image

SITE = Path(__file__).resolve().parent.parent / "site"


def whole_words(tokens):
    """TinyASR marks a token that continues the one before it, as most Korean syllables do."""
    words = []
    for token in tokens:
        if token["join"] and words:
            words[-1]["text"] += token["text"]
            words[-1]["end"] = token["end"]
        else:
            words.append({"text": token["text"], "start": token["start"], "end": token["end"]})
    return words


def main():
    source = Path(sys.argv[1])
    data = json.loads((source / "site-samples.json").read_text(encoding="utf-8"))
    for language in ("en", "ko"):
        data[language]["words"] = whole_words(data[language]["words"])
        shutil.copy(source / f"site-{language}.m4a", SITE / "public/audio" / f"{language}.m4a")
    (SITE / "src/data/samples.json").write_text(
        json.dumps(data, ensure_ascii=False, separators=(",", ":")), encoding="utf-8", newline="\n"
    )
    for shot, name in (("recording-light", "recording"), ("site-transcript", "transcript"), ("transcript-light", "playing")):
        image = Image.open(source / f"{shot}.png").convert("RGB").resize((540, 1200), Image.LANCZOS)
        image.save(SITE / "public/shots" / f"{name}.webp", quality=86, method=6)


if __name__ == "__main__":
    main()
