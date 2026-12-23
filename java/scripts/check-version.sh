#!/bin/sh
# Fails unless every place that records the version says VERSION, and VERSION is a valid release version.
#
#   scripts/check-version.sh 0.1.0
set -eu
if [ $# -ne 1 ]; then echo "usage: $0 VERSION" >&2; exit 2; fi
v="$1"
fail() { echo "version mismatch: $1" >&2; exit 1; }
echo "$v" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.]+)?$' || fail "$v is not X.Y.Z or X.Y.Z-qualifier"
case "$v" in *SNAPSHOT*) fail "SNAPSHOT versions cannot be released";; esac
[ "$(sed -n 's#^  <version>\(.*\)</version>$#\1#p' pom.xml | head -1)" = "$v" ] || fail "pom.xml"
grep -q "public static final String VERSION = \"$v\";" src/main/java/africa/paypetal/Version.java || fail "Version.java"
echo "version $v ok"
