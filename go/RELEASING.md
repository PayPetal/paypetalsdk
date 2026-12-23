# Releasing

Releases are made only by the `release` workflow (`.github/workflows/release.yml`). Nothing is published from a
laptop, and no publishing credentials are stored in this repository.

## Each release

1. On `main`, set the new version in `version.go` (for v2 and later, the module path in `go.mod` must also end in `/vN`).
   Pre-releases look like `X.Y.Z-rc.1`.
2. In `CHANGELOG.md`, give the version its own section with the date, for example `## v1.2.0 (2027-02-01)`.
   The workflow refuses a section that still says "unreleased".
3. Merge, and wait for CI to pass on `main`.
4. In the Actions tab, run **release** on `main` and enter the version (without the `v`).
5. The **build** job checks that every version field matches, that the tag does not exist yet, runs the full test
   suite and the checks, and builds the release files.
6. The **publish** job waits for a reviewer to approve the `go-release` environment. After approval it
   creates the `vX.Y.Z` tag on the tested commit (this is the release) and the GitHub release, then asks the module proxy to fetch it.

Published versions cannot be replaced. To fix a bad release, release a new patch version and add a `retract` directive for the bad version to `go.mod` in that patch release.

## One-time setup

- Create the GitHub environment `go-release` with **required reviewers**, and allow only the `main` branch to
  deploy to it.
- **Tag ruleset:** restrict creating `v*` tags to this workflow (repository admins only). The Go proxy serves
  any tag it sees, and a version, once fetched, can never be changed or deleted.
  Check with a first pre-release that the workflow can still create the tag. If the ruleset blocks it, the
  publish job stops at that step, before anything is published: add the workflow to the ruleset's bypass list
  and run it again.
- Repository secret `PAYPETAL_LEAK_PATTERNS`, used by the leak check in CI and in the release (ask the
  maintainers for its value). The release fails without it; CI skips the check when it is unavailable.
- Optional, for CI: repository secrets `PAYPETAL_SANDBOX_APP_ID` and `PAYPETAL_SANDBOX_SECRET_KEY` for the live
  sandbox tests. Never use production credentials in CI.
