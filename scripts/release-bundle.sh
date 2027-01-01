#!/usr/bin/env bash
# Builds and checks the bundle for Maven Central. It uploads nothing: docs/releasing.md has that step.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/checks.sh

unsigned=
case "${1:-}" in
    "") ;;
    --unsigned) unsigned=1 ;;
    *) fail "the only option is --unsigned, a rehearsal that Maven Central would refuse" ;;
esac

# The key leaves the environment until the signing step: tests, plugins and daemons must not see it.
key="${ORG_GRADLE_PROJECT_signingKey:-}"
password="${ORG_GRADLE_PROJECT_signingPassword:-}"
key_id="${ORG_GRADLE_PROJECT_signingKeyId:-}"
unset ORG_GRADLE_PROJECT_signingKey ORG_GRADLE_PROJECT_signingPassword ORG_GRADLE_PROJECT_signingKeyId

version="$(sed -n 's/^version=//p' gradle.properties)"
[[ -n $version ]] || fail "no version in gradle.properties"
bundle="build/central-bundle-$version.zip"

require_clean_tree() {
    local status ignored
    status="$(git status --porcelain --untracked-files=all)" || fail "git status failed"
    [[ -z $status ]] || fail "uncommitted or untracked files:
$status"
    # An ignored file among the sources would still be packed.
    ignored="$(git ls-files --others --ignored --exclude-standard -- core/src nfc/src testing/src)" ||
        fail "git ls-files failed"
    [[ -z $ignored ]] || fail "ignored files among the published sources:
$ignored"
}

require_release_texts() {
    local heading day real found
    heading="$(grep -m1 -E "^## ${version//./\\.} - [0-9]{4}-[0-9]{2}-[0-9]{2}$" CHANGELOG.md)" ||
        fail "CHANGELOG.md has no '## $version - YYYY-MM-DD' heading"
    day="${heading##* - }"
    # BSD date first, GNU second; both may roll 30 February over, hence the comparison.
    real="$(date -j -f %Y-%m-%d "$day" +%Y-%m-%d 2>/dev/null || date -d "$day" +%Y-%m-%d 2>/dev/null || true)"
    [[ $real == "$day" ]] || fail "$day in CHANGELOG.md is not a date"
    [[ ! $day > $(date +%Y-%m-%d) ]] || fail "$day in CHANGELOG.md is in the future"
    if found="$(grep -inE 'not (yet )?published|not \*\*published|unreleased' README.md CHANGELOG.md)"; then
        fail "the release commit must not say that this is unpublished:
$found"
    fi
}

if [[ -z $unsigned ]]; then
    [[ -n $key ]] || fail "ORG_GRADLE_PROJECT_signingKey is not set"
    require_clean_tree
    require_release_texts
    commit="$(git rev-parse HEAD)" || fail "git rev-parse failed"
else
    bundle="build/central-bundle-$version-unsigned.zip"
fi

# The configuration cache would keep the signing key on disk.
options=(--no-configuration-cache --no-build-cache --no-watch-fs)
logs="$(mktemp -d)"

./gradlew clean build "${options[@]}" --console=plain 2>&1 | tee "$logs/build.log"
for module in core testing nfc; do
    ran "$logs/build.log" ":$module:checkKotlinAbi"
done
for task in core:test testing:test nfc:testDebugUnitTest sample:testDebugUnitTest; do
    ran "$logs/build.log" ":$task"
    results="${task%%:*}/build/test-results/${task##*:}"
    tests="$(cat "$results"/*.xml 2>/dev/null | grep -c '<testcase ' || true)"
    [[ $tests -gt 0 ]] || fail ":$task ran no tests"
    echo "release check: :$task, $tests tests"
done

scripts/consumer-check.sh "${options[@]}"

# The lowest Kotlin that the README promises, on the JVM and for Android.
check=(./gradlew -p consumer-check -PlibraryVersion="$version" "${options[@]}" --console=plain)
"${check[@]}" :jvm:clean :jvm:build -PjvmOnly -PconsumerKotlin=2.1.0 2>&1 | tee "$logs/jvm-floor.log"
ran "$logs/jvm-floor.log" :jvm:run
ran "$logs/jvm-floor.log" :jvm:runShrunk
"${check[@]}" :android:clean :android:assembleRelease :android:checkNfcKept -PconsumerKotlin=2.2.10 2>&1 |
    tee "$logs/android-floor.log"
ran "$logs/android-floor.log" :android:compileReleaseKotlin
ran "$logs/android-floor.log" :android:checkNfcKept

# What was checked is in build/repo now. Signing publishes again, and must not change a byte of it.
published() {
    (cd build/repo && find io -type f \( -name '*.jar' -o -name '*.aar' -o -name '*.pom' -o -name '*.module' \) |
        LC_ALL=C sort)
}
digests() {
    published | (cd build/repo && xargs shasum -a 256)
}
[[ -z "$(find build/repo -name '*.asc')" ]] ||
    fail "the checks were signed: a signing key is configured outside the environment, e.g. in gradle.properties"
[[ $(published | wc -l) -eq 15 ]] || fail "expected 15 files to publish, found $(published | wc -l)"
checked="$(digests)"

publish=(./gradlew publishAllPublicationsToBuildDirectoryRepository "${options[@]}" --no-daemon --console=plain)
if [[ -z $unsigned ]]; then
    ORG_GRADLE_PROJECT_signingKey="$key" ORG_GRADLE_PROJECT_signingPassword="$password" \
        ORG_GRADLE_PROJECT_signingKeyId="$key_id" "${publish[@]}" 2>&1 | tee "$logs/publish.log"
    for module in core testing nfc; do
        ran "$logs/publish.log" ":$module:signReleasePublication"
    done
else
    "${publish[@]}" 2>&1 | tee "$logs/publish.log"
fi
[[ "$(digests)" == "$checked" ]] || fail "publishing again changed the artifacts that were checked"

signatures="not signed"
if [[ -z $unsigned ]]; then
    while IFS= read -r file; do
        [[ -f "build/repo/$file.asc" ]] || fail "$file has no signature"
    done < <(published)
    if command -v gpg >/dev/null; then
        while IFS= read -r file; do
            status="$(gpg --batch --status-fd 1 --verify "build/repo/$file.asc" "build/repo/$file" 2>/dev/null)" ||
                fail "gpg does not accept the signature of $file (is the public key in your keyring?)"
            # VALIDSIG names the signing key first and its primary key last.
            awk '$2 == "VALIDSIG" { found = 1; same = ($3 == $NF) } END { exit !(found && same) }' <<<"$status" ||
                fail "$file is not signed by a primary key; Central does not verify subkeys"
        done < <(published)
        signatures="signatures verified with gpg"
    else
        echo "release check: gpg is not installed, so the signatures are NOT verified" >&2
        signatures="signatures NOT verified"
    fi
    require_clean_tree
    [[ "$(git rev-parse HEAD)" == "$commit" ]] || fail "HEAD moved while the bundle was built"
fi

while IFS= read -r file; do
    [[ -f "build/repo/$file.md5" && -f "build/repo/$file.sha1" ]] || fail "$file has no checksums"
done < <(published)
rm -f "$bundle"
(cd build/repo && zip -qr "../../$bundle" io -x '*/maven-metadata.xml*')

if [[ -z $unsigned ]]; then
    echo "$commit" >"build/central-bundle-$version.commit"
    echo "release-bundle: $bundle is ready from commit $commit, 15 files, $signatures. Nothing was uploaded."
else
    echo "release-bundle: $bundle is ready, 15 files, UNSIGNED. Nothing was uploaded."
fi
