# Releasing

Releases are made only by the `release` workflow (`.github/workflows/release.yml`). Nothing is published from a
laptop, and no publishing credentials are stored in this repository.

## Each release

1. On `main`, set the new version in `pom.xml` and `src/main/java/africa/paypetal/Version.java`.
   Pre-releases look like `X.Y.Z-rc1` (never `-SNAPSHOT`).
2. In `CHANGELOG.md`, give the version its own section with the date, for example `## 1.2.0 (2027-02-01)`.
   The workflow refuses a section that still says "unreleased".
3. Merge, and wait for CI to pass on `main`.
4. In the Actions tab, run **release** on `main` and enter the version (without the `v`).
5. The **build** job checks that every version field matches, that the tag does not exist yet, runs the full test
   suite and the checks, and builds the release files.
6. The **publish** job waits for a reviewer to approve the `maven-central` environment. After approval it
   signs and uploads to Maven Central and waits until it is published, then creates the `vX.Y.Z` tag and GitHub release with the jars and signatures.

Published versions cannot be replaced. To fix a bad release, release a new patch version and say in the changelog and the GitHub release which version to avoid (Maven Central never removes a release).

## One-time setup

- Create the GitHub environment `maven-central` with **required reviewers**, and allow only the `main` branch to
  deploy to it.
- On central.sonatype.com, verify the `africa.paypetal` namespace (a DNS TXT record on `paypetal.africa`) and
  create a **user token**.
- Create a GPG signing key for releases, publish its public key to a keyserver (for example
  `gpg --keyserver keys.openpgp.org --send-keys KEYID`), and keep a revocation certificate offline.
- Environment secrets on `maven-central` (not repository secrets): `CENTRAL_USERNAME`, `CENTRAL_PASSWORD` (the
  user token), `MAVEN_GPG_KEY` (the armored private key) and `MAVEN_GPG_PASSPHRASE`.
- Repository secret `PAYPETAL_LEAK_PATTERNS`, used by the leak check in CI and in the release (ask the
  maintainers for its value). The release fails without it; CI skips the check when it is unavailable.
- Optional, for CI: repository secrets `PAYPETAL_SANDBOX_APP_ID` and `PAYPETAL_SANDBOX_SECRET_KEY` for the live
  sandbox tests. Never use production credentials in CI.
