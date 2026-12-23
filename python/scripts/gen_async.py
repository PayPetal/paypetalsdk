"""Generates src/paypetal/resources/_async.py from _sync.py. Run after editing _sync.py.

    python scripts/gen_async.py          # write
    python scripts/gen_async.py --check  # fail if out of date (CI)
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent / "src" / "paypetal" / "resources"
CLASSES = ["Customers", "Payments", "Collections", "Transactions", "Banks", "SubWallets", "PayoutAccounts", "Payouts",
           "TrustCore", "TrustVault"]


def transform(src: str) -> str:
    out = src
    out = out.replace(
        '"""Resources for the sync client. ``_async.py`` is generated from this file by ``scripts/gen_async.py``."""',
        '"""Resources for the async client. GENERATED from ``_sync.py`` by ``scripts/gen_async.py``: do not edit."""',
    )
    out = out.replace("from collections.abc import Callable, Mapping", "from collections.abc import Awaitable, Callable, Mapping")
    out = out.replace("from .._pagination import Page", "from .._pagination import AsyncPage, AsyncPageRequest")
    out = out.replace("SyncRequester", "AsyncRequester")
    out = out.replace("-> Callable[..., ApiResponse[Any]]:", "-> Callable[..., Awaitable[ApiResponse[Any]]]:")
    out = out.replace("    def _call(", "    async def _call(")
    out = out.replace("res = self._r.request(spec)", "res = await self._r.request(spec)")
    out = out.replace("        def fetch(p: dict[str, int]) -> Any:\n            return self._r.request(",
                      "        async def fetch(p: dict[str, int]) -> Any:\n            return (await self._r.request(")
    out = out.replace('query={**(extra or {}), **p})).data', 'query={**(extra or {}), **p}))).data')
    out = out.replace(
        "        return Page(fetch(params), params, wrap, fetch)",
        "        async def first() -> AsyncPage[T]:\n            return AsyncPage(await fetch(params), params, wrap, fetch)\n\n"
        "        return AsyncPageRequest(first)",
    )
    out = re.sub(r"-> Page\[", "-> AsyncPageRequest[", out)
    # public resource methods (4-space indent, not dunder/private, not the with_response property)
    out = re.sub(r"\n    def (?!_)(?!with_response)(\w+)\(", r"\n    async def \1(", out)
    out = out.replace("return self._call(", "return await self._call(")
    # list methods return an AsyncPageRequest (awaitable and async-iterable), so they stay plain defs
    out = re.sub(r"async def (\w+\([^)]*\)\s*-> AsyncPageRequest\[)", r"def \1", out)
    for c in CLASSES:
        out = re.sub(rf"\bclass {c}\(_Resource\)", f"class Async{c}(_Resource)", out)
        out = out.replace(f'    "{c}",\n', f'    "Async{c}",\n')
    return out


def main() -> int:
    src = (ROOT / "_sync.py").read_text()
    generated = transform(src)
    target = ROOT / "_async.py"
    if "--check" in sys.argv:
        if not target.exists() or target.read_text() != generated:
            print("resources/_async.py is out of date: run python scripts/gen_async.py", file=sys.stderr)
            return 1
        print("resources/_async.py is up to date")
        return 0
    target.write_text(generated)
    print("wrote", target)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
