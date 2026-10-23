#!/usr/bin/env python3
"""Regenerate the bundled reader fonts as GBK subsets.

Why: the five upstream CJK fonts ship tens of thousands of glyphs, but books the
reader serves only need the GBK repertoire plus ASCII; shipping the rest costs
~20MB of APK and a proportionally larger first-open projection into filesDir.

What it does:
  1. Builds the charset deterministically: every character the GBK codec can
     decode (hanzi, symbols, kana, Greek, Cyrillic, circled forms) plus printable
     ASCII and Latin-1 accented letters. Nothing is hand-picked.
  2. Subsets each source font with fontTools, keeping outlines and layout
     tables (GSUB/GPOS) of every retained glyph untouched; TrueType hinting
     instructions and the DSIG table are dropped.
  3. Verifies the result: every source character inside the charset must survive
     (zero-loss guarantee); anything dropped must be outside the charset.
  4. Writes a JSON report (sizes, SHA-256, catalogue revision = sha256[:16])
     next to the output. `ReaderFonts.kt` revisions and assets/fonts/README.md
     must be updated from that report — revision keys the persistent page
     tables, so a byte change without a revision change corrupts pagination.

Usage:
  python3 subset-reader-fonts.py --source <dir with reader_*.ttf> --output <dir>

The fonts currently packaged were produced by this charset; rerunning against
the upstream originals may not be byte-identical (fontTools versions differ),
which is fine: revisions identify the actual packaged bytes, not the tool run.
"""

from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path

from fontTools import subset
from fontTools.ttLib import TTFont

SOURCES = [
    "reader_wenkai", "reader_zhenkai", "reader_serif", "reader_xiaolai", "reader_yozai",
]


def gbk_charset() -> set[int]:
    chars: set[int] = set(range(0x20, 0x7F))  # printable ASCII
    for hi in range(0x81, 0xFF):
        for lo in range(0x40, 0xFF):
            try:
                decoded = bytes([hi, lo]).decode("gbk")
            except UnicodeDecodeError:
                continue
            if decoded:
                chars.add(ord(decoded[0]))
    # GBK has no Latin-1 accented letters; books quote them occasionally and the
    # glyphs are tiny, so add the blocks explicitly (missing glyphs cost nothing).
    chars.update(range(0x00A0, 0x0100))
    chars.update(range(0x0100, 0x0180))
    return chars


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)

    charset = gbk_charset()
    unicodes = ",".join(f"U+{c:04X}" for c in sorted(charset))
    report = []

    for name in SOURCES:
        source = args.source / f"{name}.ttf"
        output = args.output / f"{name}.ttf"
        subset.main([
            str(source), f"--output-file={output}", "--drop-tables+=DSIG",
            # TrueType hinting instructions are dropped (only Xiaolai carried a tiny
            # fpgm/prep/cvt set; WenKai Screen ships unhinted). CJK rendering on
            # Android does not rely on font-internal hinting at reading sizes.
            "--no-hinting", f"--unicodes={unicodes}",
        ])

        original = TTFont(source, lazy=True).getBestCmap()
        result = TTFont(output, lazy=True).getBestCmap()
        lost = sorted(set(original) & charset - set(result))
        if lost:
            raise SystemExit(
                f"{name}: charset coverage lost for {len(lost)} chars, e.g. "
                + ", ".join(f"U+{c:04X}" for c in lost[:8]))
        dropped = sorted(set(original) - set(result))
        outside = [c for c in dropped if c in charset]
        if outside:
            raise SystemExit(
                f"{name}: dropped chars still inside the charset: "
                + ", ".join(f"U+{c:04X}" for c in outside[:8]))

        data = output.read_bytes()
        report.append({
            "font": name,
            "originalBytes": source.stat().st_size,
            "bytes": len(data),
            "sha256": hashlib.sha256(data).hexdigest(),
            "revision": hashlib.sha256(data).hexdigest()[:16],
            "glyphs": len(result),
            "droppedOutsideCharset": len(dropped),
        })
        print(f"{name}: {len(data)} bytes, revision {report[-1]['revision']}, "
              f"cmap {len(original)} -> {len(result)}")

    report_path = args.output / "font-subset-report.json"
    report_path.write_text(json.dumps(report, indent=2) + "\n")
    print(f"report: {report_path}")


if __name__ == "__main__":
    main()
