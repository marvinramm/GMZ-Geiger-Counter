#!/usr/bin/env bash
# Checks everything a release needs before anything is built, and writes tag= and version= to $GITHUB_OUTPUT.
#   release-version.sh <file with the version> <sed expression> <tag prefix> <prefix of the changelog section>
# Needs GH_TOKEN (read access).
set -euo pipefail
FILE=$1 EXPRESSION=$2 PREFIX=$3 SECTION=$4

fail() { echo "::error::$1" >&2; exit 1; }

[ -f "$FILE" ] || fail "$FILE doesn't exist"
VERSION=$(sed -n "$EXPRESSION" "$FILE" | head -n 1)
[[ $VERSION =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail "No version like 1.2.3 in $FILE (found: \"$VERSION\")"
TAG=$PREFIX$VERSION

if [ "$GITHUB_REF_TYPE" = tag ]; then
  [ "$GITHUB_REF_NAME" = "$TAG" ] || fail "The tag is $GITHUB_REF_NAME, but $FILE contains $VERSION. Expected tag: $TAG"
elif git ls-remote --exit-code --tags origin "refs/tags/$TAG" > /dev/null; then
  fail "The tag $TAG already exists. Raise the version in $FILE, or start the workflow from this tag"
fi
if gh release view "$TAG" --json tagName > /dev/null 2>&1; then
  fail "The release $TAG already exists. Raise the version in $FILE. If it is incomplete, delete it on GitHub and start again"
fi

bash "$(dirname "${BASH_SOURCE[0]}")/release-notes.sh" "$SECTION$VERSION" "$TAG" > /dev/null

{ echo "tag=$TAG"; echo "version=$VERSION"; } >> "$GITHUB_OUTPUT"
echo "Release $TAG"
