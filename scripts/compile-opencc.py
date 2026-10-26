#!/usr/bin/env python3
"""Compile APK OpenCC assets without changing JavaScript UTF-16 offsets."""

import argparse
import json
import os
from pathlib import Path
import tempfile
import unicodedata


def utf16(value):
    return value.encode("utf-16-be", errors="surrogatepass")


def kotlin_blank(value):
    return all(
        char in "\t\n\v\f\r\x1c\x1d\x1e\x1f"
        or unicodedata.category(char) in ("Zs", "Zl", "Zp")
        for char in value
    )


def compile_dictionary(source_dir, prefix):
    entries = {}
    # Phrases intentionally replace Characters entries, matching the former runtime compiler.
    for suffix in ("Characters", "Phrases"):
        with (source_dir / f"{prefix}{suffix}.txt").open(
            encoding="utf-8", errors="replace", newline=None
        ) as source_file:
            for raw_line in source_file:
                line = raw_line.removesuffix("\n")
                if kotlin_blank(line) or line.startswith("#") or "\t" not in line:
                    continue
                source, replacements = line.split("\t", 1)
                replacement = replacements.split(" ", 1)[0]
                if source and len(utf16(source)) == len(utf16(replacement)):
                    entries[source] = replacement
    grouped = {}
    # A code-point length check or bucket key breaks supplementary-plane characters in JS.
    # Equal-length ties cannot shadow each other; UTF-16 lexical ties make builds deterministic.
    for source in sorted(entries, key=lambda value: (-len(utf16(value)), utf16(value))):
        first = utf16(source)[:2].decode("utf-16-be", errors="surrogatepass")
        grouped.setdefault(first, []).append([source, entries[source]])
    serialized = json.dumps(grouped, ensure_ascii=False, separators=(",", ":"), sort_keys=True)
    # Keep normal Chinese text compact while escaping isolated surrogate bucket keys safely.
    return serialized.encode("utf-8", errors="backslashreplace") + b"\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-dir", type=Path, required=True)
    parser.add_argument("--output-dir", type=Path, required=True)
    args = parser.parse_args()
    destination = args.output_dir / "opencc" / "compiled"
    destination.mkdir(parents=True, exist_ok=True)
    staged = []
    try:
        # Stage complete files before publishing. A failed task never packages partial JSON.
        for prefix in ("ST", "TS"):
            data = compile_dictionary(args.source_dir, prefix)
            # Stage outside the registered assets root, so even a killed build cannot ship a
            # temporary partial file. Its sibling location keeps os.replace on one filesystem.
            with tempfile.NamedTemporaryFile(dir=args.output_dir.parent, prefix=".opencc-", delete=False) as file:
                staged.append((Path(file.name), destination / f"{prefix}.json"))
                file.write(data)
                file.flush()
                os.fsync(file.fileno())
            print(f"{prefix}: {len(data)} bytes")
        for temporary, target in staged:
            os.replace(temporary, target)
    finally:
        for temporary, _ in staged:
            temporary.unlink(missing_ok=True)


if __name__ == "__main__":
    main()
