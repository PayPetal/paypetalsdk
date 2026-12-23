# internal/ — DO NOT PUBLISH

This folder holds working notes that cite private backend code (file paths, service names, line numbers):

- `MISMATCHES.md` — docs vs backend behaviour, severity-ordered.
- `QUESTIONS.md` — decisions needed from the PayPetal team.
- `DESIGN.md` — SDK design and the per-endpoint double-payment proof.

None of these files may be copied into `node/`, `python/`, `php/`, `java/`, `go/`, any published package,
or any public repository. Each package's CI secret/path scan should fail if it finds the strings
`PaypetaApi`, `com/paypetal/` or `MISMATCHES`.
