"""Remove native debug symbols without rebuilding or changing the installed app's code."""

import copy
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import zipfile


def is_old_signature(name: str) -> bool:
    """Old JAR signatures cannot survive a ZIP rewrite; APK signing regenerates the signature."""
    upper: str = name.upper()
    return upper == "META-INF/MANIFEST.MF" or (
        upper.startswith("META-INF/") and upper.endswith((".SF", ".RSA", ".DSA", ".EC"))
    )


def repack(source: Path, output: Path, symbols: Path, strip: Path) -> dict[str, int]:
    """Preserve every non-signature payload, stripping only shared-library symbol data."""
    native_before: int = 0
    native_after: int = 0
    with tempfile.TemporaryDirectory(prefix="eread-native-strip-") as directory:
        root: Path = Path(directory).resolve()
        with zipfile.ZipFile(source) as original, zipfile.ZipFile(output, "w") as package, \
                zipfile.ZipFile(symbols, "w", compression=zipfile.ZIP_DEFLATED) as debug:
            for item in original.infolist():
                if is_old_signature(item.filename):
                    continue
                payload: bytes = original.read(item)
                if item.filename.startswith("lib/") and item.filename.endswith(".so"):
                    target: Path = (root / item.filename).resolve()
                    if not target.is_relative_to(root):
                        raise ValueError(f"Unsafe APK native path: {item.filename}")
                    target.parent.mkdir(parents=True, exist_ok=True)
                    target.write_bytes(payload)
                    debug.writestr(item.filename, payload)
                    native_before += len(payload)
                    subprocess.run([str(strip), "--strip-unneeded", str(target)], check=True)
                    payload = target.read_bytes()
                    native_after += len(payload)
                package.writestr(copy.copy(item), payload)
    return {"native_before": native_before, "native_after": native_after,
            "original_apk": source.stat().st_size, "unsigned_apk": output.stat().st_size}


def main(arguments: list[str]) -> None:
    """Explicit paths make this packaging operation independent of the developer's signing files."""
    if len(arguments) != 5:
        raise SystemExit("Usage: repack-apk.py <source.apk> <unsigned.apk> <symbols.zip> <llvm-strip>")
    print(json.dumps(repack(Path(arguments[1]), Path(arguments[2]), Path(arguments[3]), Path(arguments[4]))))


if __name__ == "__main__":
    main(sys.argv)
