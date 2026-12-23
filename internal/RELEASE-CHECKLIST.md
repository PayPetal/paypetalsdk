# Release checklist — INTERNAL, never publish

Phase 4 (2026-12-23): every SDK has `.github/workflows/release.yml`, `RELEASING.md`,
`scripts/check-version.sh`, `scripts/release-notes.sh` and `.github/dependabot.yml`. Nothing has been published,
no repository exists yet, and no registry has been contacted.

## How every release works

Manual `workflow_dispatch` on `main` with a version → **build** job (version fields match, CHANGELOG section is
dated, tag does not exist, full test suite, leak check, build) → **publish** job waits for approval on a GitHub
environment → publishes → creates the `vX.Y.Z` tag on the tested commit and the GitHub release.
For PHP and Go, creating the tag is the publication, so it happens only inside the approved job.

| SDK | Environment | Credentials | Release files |
|---|---|---|---|
| Node | `npm` | OIDC trusted publishing (no secret) | tested `.tgz`, npm provenance + GitHub attestation |
| Python | `pypi` | OIDC trusted publishing (no secret) | tested wheel + sdist, PyPI attestations |
| PHP | `packagist` | none needed; optional `PACKAGIST_USERNAME` / `PACKAGIST_TOKEN` (safe token) | tag; `composer archive` zip attached |
| Java | `maven-central` | `CENTRAL_USERNAME`, `CENTRAL_PASSWORD`, `MAVEN_GPG_KEY`, `MAVEN_GPG_PASSPHRASE` | signed jars; rebuilt in the publish job |
| Go | `go-release` | none | tag only |

Every repo also needs the `PAYPETAL_LEAK_PATTERNS` repository secret: the release fails without it, and CI
skips the leak check when it is unavailable (pull requests from forks).

## Before the first release (decisions and one-time setup)

1. **Q28:** confirm the names: npm `paypetal`, PyPI `paypetal`, Packagist `paypetal/paypetal-php`, Maven
   `africa.paypetal:paypetal-java`, GitHub repos `PayPetal/paypetal-{node,python,php,java,go}` (assumed by the POM
   `<scm>`, Packagist and Go module path; change them if the repos get other names).
2. **Security contact:** replace `<SECURITY_CONTACT_EMAIL>` in every `SECURITY.md`.
3. **Leak-check names:** done 2026-12-23. All five leak checkers read the patterns from
   `internal/leak-patterns.txt` or the `PAYPETAL_LEAK_PATTERNS` secret, and print only pattern numbers. No repo
   contains an internal name any more (checked with a case-sensitive grep over all five, excluding ignored
   folders). Create the secret in every repo with the non-comment lines of `internal/leak-patterns.txt`.
4. Date each `CHANGELOG.md` section (`## 0.1.0 (YYYY-MM-DD)`); the workflows refuse "unreleased".
5. GitHub, per repo: create the environment with required reviewers and the `main`-only deployment rule;
   tag rulesets for PHP and Go; secrets above as **environment** secrets.
6. npm: add the trusted publisher (`release.yml`, environment `npm`). npm may need the package to exist first; if
   so, publish 0.1.0 once by hand with a short-lived token, then require trusted publishing and revoke the token.
7. PyPI: add a pending trusted publisher (`release.yml`, environment `pypi`).
8. Packagist: submit the repo, enable the GitHub hook.
9. Maven Central: verify the `africa.paypetal` namespace (DNS TXT on paypetal.africa), create a user token,
   create and publish a release GPG key, store its revocation certificate offline.
10. Go: nothing to register. Note that a fetched version can never be changed; prefer `v0.1.0-rc.1` first.

## Verified locally (2026-12-23)

- `actionlint` (with shellcheck) passes on all five `release.yml` files.
- `check-version.sh` passes for 0.1.0 and fails for a mismatch in all five SDKs; `release-notes.sh` extracts a
  dated section and refuses a missing or "unreleased" one.
- Artifact names the workflows expect exist after `npm pack`, `python -m build` (+ `twine check --strict`),
  `composer archive`. `RELEASING.md` and `scripts/` are not in any package.
- Java: `-Prelease verify` signed all four artifacts with a throwaway key (Bouncy Castle signer, no gpg binary),
  and `gpg --verify` gave "Good signature" for each. The throwaway key was deleted. The normal build is unchanged
  (180 tests, nothing signed).

## Not tested (cannot be, without the real accounts)

The OIDC exchanges with npm and PyPI, the Central Portal upload, the Packagist ping, the Go proxy fetch, GitHub
environment approvals and the tag rulesets. Do the first release as a pre-release (`0.1.0-rc.1` / `0.1.0rc1`) to
exercise them, except Maven Central, where a pre-release is just as permanent.

Action versions are pinned to commit SHAs (resolved from the public tags on 2026-12-23); Dependabot keeps them
current. The older `ci.yml` files still use major-version tags.
