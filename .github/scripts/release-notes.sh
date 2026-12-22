#!/usr/bin/env bash
# Prints the section "## [<name>]" of CHANGELOG.md, followed by a footer, as release notes.
#   release-notes.sh <name> <tag> [footer file]
# Fails if the section is missing, empty or still marked as unreleased.
set -euo pipefail
NAME=$1 TAG=$2 FOOTER=${3:-}
ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
URL=${GITHUB_SERVER_URL:-https://github.com}/${GITHUB_REPOSITORY:-marvinramm/GMZ-Geiger-Counter}

fail() { echo "::error file=CHANGELOG.md::$1" >&2; exit 1; }

heading=$(NAME=$NAME awk 'index($0, "## [" ENVIRON["NAME"] "]") == 1 { print; exit }' "$ROOT/CHANGELOG.md")
[ -n "$heading" ] || fail "CHANGELOG.md has no section \"## [$NAME]\""
case $heading in *[Uu]nreleased*) fail "CHANGELOG.md: replace \"Unreleased\" with the date in \"$heading\"" ;; esac

section=$(NAME=$NAME awk '
  index($0, "## [" ENVIRON["NAME"] "]") == 1 { found = 1; next }
  found && /^## / { exit }
  found && /^\[[^]]+\]: / { next }
  found { print }
' "$ROOT/CHANGELOG.md")
[ -n "${section//[[:space:]]/}" ] || fail "The section \"## [$NAME]\" of CHANGELOG.md is empty"

# Relative links only work inside the repository. Placeholders of the footer: {repo}, {version}
{ printf '%s\n' "$section"; [ -z "$FOOTER" ] || cat "$ROOT/$FOOTER"; } \
  | sed -E "s#\]\(([A-Za-z0-9_./-]+\.(md|csv|pdf))(\#[A-Za-z0-9_-]+)?\)#](\{repo\}/blob/$TAG/\1\3)#g" \
  | sed -e "s|{repo}|$URL|g" -e "s|{version}|${NAME##* }|g"
