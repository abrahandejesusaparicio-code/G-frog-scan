#!/usr/bin/env bash
# Publish a new version of G-frog Scan to GitHub Releases.
# Obtainium on your phone sees the new release and offers to update.
#
#   ./release.sh 1.2 "Added X, fixed Y"
set -euo pipefail
cd "$(dirname "$0")"

NAME="${1:?usage: ./release.sh <versionName e.g. 1.2> [notes]}"
NOTES="${2:-G-frog Scan $NAME}"
export JAVA_HOME="${JAVA_HOME:-/opt/android-studio/jbr}"

[ -f keystore/keystore.properties ] || { echo "Missing keystore/ — restore your backup first."; exit 1; }
if [ -n "$(git status --porcelain)" ]; then echo "Commit your changes first."; exit 1; fi
if git rev-parse "v$NAME" >/dev/null 2>&1; then echo "v$NAME already exists."; exit 1; fi

CODE=$(( $(grep versionCode version.properties | cut -d= -f2) + 1 ))
printf 'versionCode=%s\nversionName=%s\n' "$CODE" "$NAME" > version.properties

./gradlew assembleRelease --console=plain -q
APK="G-frog-Scan-$NAME.apk"
cp app/build/outputs/apk/release/app-release.apk "$APK"

git add version.properties
git commit -qm "Release $NAME"
git tag "v$NAME"
git push -q origin HEAD --tags
gh release create "v$NAME" "$APK" --title "G-frog Scan $NAME" --notes "$NOTES"
rm "$APK"
echo "Released $NAME (versionCode $CODE)."
