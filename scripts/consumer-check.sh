#!/usr/bin/env bash
# Publishes the library into build/repo and builds the consumer project from there. Arguments go to both.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/checks.sh

version="$(sed -n 's/^version=//p' gradle.properties)"
log="build/consumer-check.log"
# Only what this run publishes may be found.
rm -rf build/repo
./gradlew publishAllPublicationsToBuildDirectoryRepository "$@"
mkdir -p build
./gradlew -p consumer-check clean build -PlibraryVersion="$version" "$@" --console=plain 2>&1 | tee "$log"

ran "$log" :jvm:run
built "$log" :jvm:shrink
ran "$log" :jvm:runShrunk
# Once as built and once after R8.
for line in "in memory: paid" "over HTTP: paid"; do
    [[ $(grep -c "^$line" "$log") -eq 2 ]] || fail "expected '$line' twice"
done
if [[ " $* " != *" -PjvmOnly "* ]]; then
    built "$log" :android:minifyReleaseWithR8
    ran "$log" :android:checkNfcKept
    built "$log" :nfc-only:minifyReleaseWithR8
fi
