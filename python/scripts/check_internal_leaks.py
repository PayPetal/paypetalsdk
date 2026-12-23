"""Fails if anything that would be published mentions an internal name, path or note.

Scans the source tree and, if present, every file inside the built wheel and sdist in dist/.

    python scripts/check_internal_leaks.py

The patterns are deliberately not in this repository. They are read from the PAYPETAL_LEAK_PATTERNS
environment variable (a CI secret), or from ../internal/leak-patterns.txt in the SDK workspace: one regular
expression per line (a leading (?i) means case-insensitive), # for comments.
"""

from __future__ import annotations

import os
import re
import sys
import tarfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TARGETS = ["src", "examples", "README.md", "CHANGELOG.md", "SECURITY.md", "pyproject.toml"]
# Files that must never be inside a published artifact (internal note names are covered by the patterns,
# which are also matched against every path).
FORBIDDEN_NAMES = re.compile(r"(^|/)(\.env[^/]*|tests/fixtures/.*)$")


def load_patterns() -> list[re.Pattern[str]]:
    text = os.environ.get("PAYPETAL_LEAK_PATTERNS", "")
    if not text.strip():
        file = ROOT.parent / "internal" / "leak-patterns.txt"
        if not file.is_file():
            print("no patterns: set PAYPETAL_LEAK_PATTERNS or provide ../internal/leak-patterns.txt", file=sys.stderr)
            raise SystemExit(2)
        text = file.read_text("utf-8")
    out = [re.compile(line.strip()) for line in text.splitlines() if line.strip() and not line.strip().startswith("#")]
    if not out:
        print("no patterns found", file=sys.stderr)
        raise SystemExit(2)
    return out


PATTERNS = load_patterns()


def scan_text(name: str, text: str, hits: list[str]) -> None:
    # Report the pattern number, not the pattern, so CI logs don't reveal it either.
    hits.extend(f"{name}: matches internal pattern #{i}" for i, rx in enumerate(PATTERNS, 1) if rx.search(text) or rx.search(name))


def main() -> int:
    hits: list[str] = []
    files = 0
    for t in TARGETS:
        p = ROOT / t
        paths = [f for f in p.rglob("*") if f.is_file()] if p.is_dir() else [p] if p.exists() else []
        for f in paths:
            if "__pycache__" in f.parts:
                continue
            files += 1
            scan_text(str(f.relative_to(ROOT)), f.read_text("utf-8", errors="replace"), hits)
    for art in sorted((ROOT / "dist").glob("*")):
        members: list[tuple[str, bytes]] = []
        if art.suffix == ".whl":
            with zipfile.ZipFile(art) as z:
                members = [(n, z.read(n)) for n in z.namelist()]
        elif art.name.endswith(".tar.gz"):
            with tarfile.open(art) as tf:
                for m in tf.getmembers():
                    fh = tf.extractfile(m) if m.isfile() else None
                    if fh is not None:
                        members.append((m.name, fh.read()))
        for name, data in members:
            files += 1
            if FORBIDDEN_NAMES.search(name):
                hits.append(f"{art.name}: forbidden file {name}")
            scan_text(f"{art.name}:{name}", data.decode("utf-8", errors="replace"), hits)
    if hits:
        print("Internal references found in publishable files:\n  " + "\n  ".join(hits), file=sys.stderr)
        return 1
    print(f"no internal references in {files} publishable files")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
