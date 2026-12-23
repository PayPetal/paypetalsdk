# Releasing

Releases are made only by the `release` workflow (`.github/workflows/release.yml`). Nothing is published from a
laptop, and no publishing credentials are stored in this repository.

## Each release

1. On `main`, set the new version in `package.json`, `package-lock.json` (run `npm version X.Y.Z --no-git-tag-version`) and `src/version.ts`.
   Pre-releases look like `X.Y.Z-rc.1` (published under the `next` dist-tag).
2. In `CHANGELOG.md`, give the version its own section with the date, for example `## 1.2.0 (2027-02-01)`.
   The workflow refuses a section that still says "unreleased".
3. Merge, and wait for CI to pass on `main`.
4. In the Actions tab, run **release** on `main` and enter the version (without the `v`).
5. The **build** job checks that every version field matches, that the tag does not exist yet, runs the full test
   suite and the checks, and builds the release files.
6. The **publish** job waits for a reviewer to approve the `npm` environment. After approval it
   publishes the tested tarball with provenance, then creates the `vX.Y.Z` tag and GitHub release.

Published versions cannot be replaced. To fix a bad release, release a new patch version and deprecate the bad one with `npm deprecate paypetal@X.Y.Z "reason"`.

## One-time setup

- Create the GitHub environment `npm` with **required reviewers**, and allow only the `main` branch to
  deploy to it.
- On npmjs.com, add a **trusted publisher** for the `paypetal` package: GitHub Actions, this repository,
  workflow `release.yml`, environment `npm`. npm currently lets you add one only to a package that already exists,
  so the very first publish may have to be done once by hand (then turn on "require trusted publishing" and
  revoke any token you used).
- Repository secret `PAYPETAL_LEAK_PATTERNS`, used by the leak check in CI and in the release (ask the
  maintainers for its value). The release fails without it; CI skips the check when it is unavailable.
- Optional, for CI: repository secrets `PAYPETAL_SANDBOX_APP_ID` and `PAYPETAL_SANDBOX_SECRET_KEY` for the live
  sandbox tests. Never use production credentials in CI.
