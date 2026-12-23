#!/bin/sh
# Fails unless every place that records the version says VERSION, and VERSION is a valid release version.
#
#   scripts/check-version.sh 0.1.0
set -eu
if [ $# -ne 1 ]; then echo "usage: $0 VERSION" >&2; exit 2; fi
v="$1"
fail() { echo "version mismatch: $1" >&2; exit 1; }
echo "$v" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?$' || fail "$v is not semver (X.Y.Z or X.Y.Z-pre.N)"
[ "$(node -p 'require("./package.json").version')" = "$v" ] || fail "package.json"
grep -qx "export const VERSION = '$v';" src/version.ts || fail "src/version.ts"
[ "$(node -p 'require("./package-lock.json").version')" = "$v" ] || fail "package-lock.json"
echo "version $v ok"
