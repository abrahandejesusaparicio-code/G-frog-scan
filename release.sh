#!/usr/bin/env bash
# Publish G-frog Scan to GitHub Releases. Installed apps find it through the
# built-in updater (it reads releases/latest); Obtainium works too.
#
#   ./release.sh 1.4 "Added X, fixed Y"   new version: new tag and release
#   ./release.sh fix "Fixed Z"            fix: new build uploaded into the latest
#                                         release (same version name, no new release)
#
# Every APK is named G-frog-Scan-<version>-build<versionCode>.apk. The updater
# compares that build number with the installed one, so a fix dropped into the
# same release still reaches phones (1.3.2 and later).
set -euo pipefail
cd "$(dirname "$0")"

MODE="${1:?usage: ./release.sh <versionName e.g. 1.4> [notes]  |  ./release.sh fix [notes]}"
export JAVA_HOME="${JAVA_HOME:-/opt/android-studio/jbr}"

[ -f keystore/keystore.properties ] || { echo "Missing keystore/ — restore your backup first."; exit 1; }
if [ -n "$(git status --porcelain)" ]; then echo "Commit your changes first."; exit 1; fi

CODE=$(( $(grep versionCode version.properties | cut -d= -f2) + 1 ))

if [ "$MODE" = fix ]; then
  TAG=$(gh release view --json tagName -q .tagName)
  NAME="${TAG#v}"
  NOTES="${2:-}"
else
  NAME="$MODE"
  TAG="v$NAME"
  NOTES="${2:-G-frog Scan $NAME}"
  if git rev-parse "$TAG" >/dev/null 2>&1; then echo "$TAG already exists. For a fix to it, use: ./release.sh fix \"notes\""; exit 1; fi
fi

printf 'versionCode=%s\nversionName=%s\n' "$CODE" "$NAME" > version.properties
./gradlew assembleRelease --console=plain -q
APK="G-frog-Scan-$NAME-build$CODE.apk"
cp app/build/outputs/apk/release/app-release.apk "$APK"

git add version.properties
if [ "$MODE" = fix ]; then
  git commit -qm "Release $NAME (build $CODE)"
  git push -q origin HEAD
  # swap the APK: upload the new build, then remove the older ones
  gh release upload "$TAG" "$APK"
  for old in $(gh release view "$TAG" --json assets -q '.assets[].name' | grep '\.apk$' | grep -vx "$APK"); do
    gh release delete-asset "$TAG" "$old" -y
  done
  [ -n "$NOTES" ] && gh release edit "$TAG" --notes "$NOTES"
else
  git commit -qm "Release $NAME"
  git tag "$TAG"
  git push -q origin HEAD --tags
  gh release create "$TAG" "$APK" --title "G-frog Scan $NAME" --notes "$NOTES"
fi
rm "$APK"
echo "Released $NAME (build $CODE)."
