#!/bin/sh
# Fails unless every place that records the version says VERSION, and VERSION is a valid release version.
#
#   scripts/check-version.sh 0.1.0
set -eu
if [ $# -ne 1 ]; then echo "usage: $0 VERSION" >&2; exit 2; fi
v="$1"
fail() { echo "version mismatch: $1" >&2; exit 1; }
echo "$v" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+(-(alpha|beta|RC)[0-9]*)?$' || fail "$v is not X.Y.Z or X.Y.Z-(alpha|beta|RC)N"
grep -q "public const VERSION = '$v';" src/Version.php || fail "src/Version.php"
! grep -q '"version"' composer.json || fail "composer.json must not set version (Packagist uses the tag)"
echo "version $v ok"
