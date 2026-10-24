"""Generate immutable font coverage for every supported OpenCC display mode."""

import hashlib
import json
from pathlib import Path
import sys


def conversion_edges(path: Path) -> set[tuple[int, int]]:
    """Overapproximate equal-UTF-16-length conversions without depending on phrase context."""
    edges: set[tuple[int, int]] = set()
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#") or "\t" not in line:
            continue
        source, alternatives = line.split("\t", 1)
        inputs: list[int] = list(map(ord, source))
        for target in alternatives.split(" "):
            if len(source.encode("utf-16-le")) != len(target.encode("utf-16-le")):
                continue
            outputs: list[int] = list(map(ord, target))
            pairs: list[tuple[int, int]] = list(zip(inputs, outputs)) if len(inputs) == len(outputs) else [
                (origin, converted) for origin in inputs for converted in outputs
            ]
            edges.update((origin, converted) for origin, converted in pairs if origin != converted)
    return edges


def coverage_data(paths: list[Path]) -> str:
    """Sort and fingerprint normalized dictionaries so Windows and Linux generate identical assets."""
    digest = hashlib.sha256()
    adjacency: dict[int, set[int]] = {}
    for path in paths:
        digest.update(path.name.encode("utf-8"))
        digest.update(path.read_text(encoding="utf-8").encode("utf-8"))
        for origin, converted in conversion_edges(path):
            adjacency.setdefault(origin, set()).add(converted)
    lines: list[str] = [f"# source-sha256={digest.hexdigest()}"]
    lines.extend(f"{origin:x}\t{','.join(format(point, 'x') for point in sorted(targets))}"
                 for origin, targets in sorted(adjacency.items()))
    return "\n".join(lines) + "\n"


def main(arguments: list[str]) -> None:
    """Write only the requested build asset; missing dictionary inputs are an explicit failure."""
    if len(arguments) != 3:
        raise SystemExit("Usage: generate-font-coverage.py <opencc-directory> <output.tsv>")
    source: Path = Path(arguments[1])
    output: Path = Path(arguments[2])
    paths: list[Path] = [source / name for name in
                         ("STCharacters.txt", "STPhrases.txt", "TSCharacters.txt", "TSPhrases.txt")]
    for path in paths:
        if not path.is_file():
            raise FileNotFoundError(f"Required OpenCC dictionary is missing: {path}")
    data: str = coverage_data(paths)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(data, encoding="utf-8", newline="\n")
    print(json.dumps({"output": str(output), "sources": len(paths), "rows": len(data.splitlines()) - 1}))


if __name__ == "__main__":
    main(sys.argv)
