#!/bin/sh
# Fails unless every place that records the version says VERSION, and VERSION is a valid release version.
#
#   scripts/check-version.sh 0.1.0
set -eu
if [ $# -ne 1 ]; then echo "usage: $0 VERSION" >&2; exit 2; fi
v="$1"
fail() { echo "version mismatch: $1" >&2; exit 1; }
echo "$v" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+((a|b|rc)[0-9]+)?$' || fail "$v is not X.Y.Z or X.Y.Z(a|b|rc)N"
grep -qx "version = \"$v\"" pyproject.toml || fail "pyproject.toml"
grep -qx "VERSION = \"$v\"" src/paypetal/_version.py || fail "src/paypetal/_version.py"
echo "version $v ok"
