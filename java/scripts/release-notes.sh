#!/bin/sh
# Prints the CHANGELOG.md section for a version, for the GitHub release notes.
# Fails if the section is missing or its heading still says "unreleased".
#
#   scripts/release-notes.sh 0.1.0
set -eu
if [ $# -ne 1 ]; then
  echo "usage: $0 VERSION" >&2
  exit 2
fi
awk -v v="$1" '
  /^## / {
    if (found) exit
    h = $0; sub(/^## v?/, "", h); split(h, parts, " ")
    if (parts[1] == v) {
      found = 1
      if (tolower($0) ~ /unreleased/) { bad = 1; exit }
      next
    }
  }
  found { print }
  END {
    if (!found) { print "CHANGELOG.md has no section for " v > "/dev/stderr"; exit 1 }
    if (bad) { print "CHANGELOG.md section for " v " is still marked unreleased; date it first" > "/dev/stderr"; exit 1 }
  }
' CHANGELOG.md
