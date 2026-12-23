# Releasing

Releases are made only by the `release` workflow (`.github/workflows/release.yml`). Nothing is published from a
laptop, and no publishing credentials are stored in this repository.

## Each release

1. On `main`, set the new version in `pyproject.toml` and `src/paypetal/_version.py`.
   Pre-releases look like `X.Y.ZrcN` (or `aN`, `bN`).
2. In `CHANGELOG.md`, give the version its own section with the date, for example `## 1.2.0 (2027-02-01)`.
   The workflow refuses a section that still says "unreleased".
3. Merge, and wait for CI to pass on `main`.
4. In the Actions tab, run **release** on `main` and enter the version (without the `v`).
5. The **build** job checks that every version field matches, that the tag does not exist yet, runs the full test
   suite and the checks, and builds the release files.
6. The **publish** job waits for a reviewer to approve the `pypi` environment. After approval it
   uploads the tested wheel and sdist (PyPI adds attestations), then creates the `vX.Y.Z` tag and GitHub release.

Published versions cannot be replaced. To fix a bad release, release a new patch version and yank the bad one on PyPI.

## One-time setup

- Create the GitHub environment `pypi` with **required reviewers**, and allow only the `main` branch to
  deploy to it.
- On pypi.org, add a **trusted publisher** for the `paypetal` project (a "pending publisher" works before the
  first release): this repository, workflow `release.yml`, environment `pypi`.
- Repository secret `PAYPETAL_LEAK_PATTERNS`, used by the leak check in CI and in the release (ask the
  maintainers for its value). The release fails without it; CI skips the check when it is unavailable.
- Optional, for CI: repository secrets `PAYPETAL_SANDBOX_APP_ID` and `PAYPETAL_SANDBOX_SECRET_KEY` for the live
  sandbox tests. Never use production credentials in CI.
