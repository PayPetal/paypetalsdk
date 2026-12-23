#!/bin/sh
# Fails unless every place that records the version says VERSION, and VERSION is a valid release version.
#
#   scripts/check-version.sh 0.1.0
set -eu
if [ $# -ne 1 ]; then echo "usage: $0 VERSION" >&2; exit 2; fi
v="$1"
fail() { echo "version mismatch: $1" >&2; exit 1; }
echo "$v" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?$' || fail "$v is not semver (X.Y.Z or X.Y.Z-pre.N)"
grep -qx "const Version = \"$v\"" version.go || fail "version.go"
case "$v" in [0-1].*) ;; *) grep -q "^module github.com/PayPetal/paypetal-go/v${v%%.*}$" go.mod || fail "go.mod needs a /v${v%%.*} module path for a v2+ release";; esac
echo "version $v ok"
