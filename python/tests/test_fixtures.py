from __future__ import annotations

import json
from pathlib import Path

import pytest

from .fixture_runner import FIXTURES_DIR, list_fixtures, run_api_fixture, run_webhook_fixture

FILES = list_fixtures()


def test_fixtures_present() -> None:
    assert len(FILES) > 100, f"expected the shared fixtures in {FIXTURES_DIR}"


def _id(p: Path) -> str:
    return str(p.relative_to(FIXTURES_DIR))


@pytest.mark.parametrize("path", FILES, ids=_id)
@pytest.mark.parametrize("mode", ["sync", "async"])
def test_fixture(path: Path, mode: str) -> None:
    fx = json.loads(path.read_text())
    if fx.get("kind") == "webhook":
        if mode == "async":
            pytest.skip("webhooks are synchronous")
        failures = run_webhook_fixture(fx)
    else:
        failures = run_api_fixture(fx, mode)
    assert failures == [], f"{fx['name']}\n  " + "\n  ".join(failures)
