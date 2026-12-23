"""Copies the shared fixtures from the monorepo's spec/fixtures into tests/fixtures.

    python scripts/sync_fixtures.py          # copy
    python scripts/sync_fixtures.py --check  # fail if tests/fixtures drifted (CI)
"""

from __future__ import annotations

import shutil
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent.parent
SRC = HERE.parent / "spec" / "fixtures"
DST = HERE / "tests" / "fixtures"


def files(root: Path) -> dict[str, bytes]:
    return {str(p.relative_to(root)): p.read_bytes() for p in sorted(root.rglob("*")) if p.is_file()}


def main() -> int:
    if not SRC.exists():
        print("No ../spec/fixtures (standalone checkout); using tests/fixtures as is.")
        return 0
    if "--check" in sys.argv:
        if files(SRC) != (files(DST) if DST.exists() else {}):
            print("tests/fixtures is out of date. Run: python scripts/sync_fixtures.py", file=sys.stderr)
            return 1
        print(f"fixtures in sync ({len(files(SRC))} files)")
        return 0
    shutil.rmtree(DST, ignore_errors=True)
    shutil.copytree(SRC, DST)
    print(f"synced {len(files(DST))} fixture files")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
