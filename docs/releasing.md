# Releasing

Nothing is published without the owner's explicit yes. No script or Gradle task in this repository uploads anything:
the upload is the `curl` call below, run by the owner. **A version on Maven Central cannot be changed or deleted.**

## Once, by the owner

1. Make `https://github.com/Antik21/payment-arrivals` public: the POMs point to it.
2. Sign in to the [Central Portal](https://central.sonatype.com) and check that the namespace `io.github.antik21` is
   listed as verified, in this spelling. [How namespaces are verified](https://central.sonatype.org/register/namespace/).
3. Make the signing key. **The name and the address in it become public for ever**: key servers do not forget them.
   Use a handle and an address that may be public, such as the `noreply` address GitHub gives you.

   ```sh
   gpg --quick-generate-key "Antik21 <address that may be public>" rsa4096 sign 2y   # asks for a password
   gpg --list-secret-keys --keyid-format long                                        # shows the fingerprint
   gpg --keyserver keyserver.ubuntu.com --send-keys <fingerprint>                    # publishes the public half
   ```

   This makes a primary key without a signing subkey, which is what Central verifies
   ([requirements](https://central.sonatype.org/publish/requirements/gpg/)). Keep the private half, and a revocation
   certificate, outside this repository.
4. In the Portal, generate a user token.

## Each release, by the owner

Everything below is run in one shell, from the root of the project.

1. Set `version` in `gradle.properties`, the one place for it.
2. Make the texts those of a released version, because the tag will point to this commit. In `CHANGELOG.md` replace
   `Unreleased` with today's date and delete "Not published anywhere yet". In `README.md` replace the "Status:
   unreleased" line and the "Not published yet" paragraph with where the version is, and the new version in the
   coordinates. The script refuses "unreleased" and "not published" in these two files.
3. Read the diff of the public declarations since the last release. The API check does not see nullability, results of
   `suspend` functions or type arguments ([ADR 0035](adr/0035-public-api-check.md)).
   `git diff v<last version> -- core/src/main nfc/src/main testing/src/main`; for the first release, read them whole.
4. Run the checks that no script runs: `./gradlew :core:localNetworkTest -Psurfpool=<binary>` and the sample on an
   emulator ([test plan](test-plan.md)). Record them in the [test report](test-report.md).
5. Commit. The bundle script refuses changed and untracked files.
6. Give the shell the secrets, without putting them into a file:

   ```sh
   export JAVA_HOME=/path/to/jdk-21 ANDROID_HOME=/path/to/android-sdk
   export ORG_GRADLE_PROJECT_signingKey="$(gpg --armor --export-secret-keys <fingerprint>)"
   printf 'Key password: ' && read -rs ORG_GRADLE_PROJECT_signingPassword && export ORG_GRADLE_PROJECT_signingPassword
   printf 'Token name: ' && read -r CENTRAL_USERNAME
   printf 'Token password: ' && read -rs CENTRAL_PASSWORD
   version="$(sed -n 's/^version=//p' gradle.properties)"
   ```

7. Build, check, sign and upload, as one command (bash or zsh):

   ```sh
   scripts/release-bundle.sh && curl --fail-with-body \
     -H @<(printf 'Authorization: Bearer %s' "$(printf '%s:%s' "$CENTRAL_USERNAME" "$CENTRAL_PASSWORD" | base64 | tr -d '\n')") \
     -F "bundle=@build/central-bundle-$version.zip" \
     "https://central.sonatype.com/api/v1/publisher/upload?name=payment-arrivals-$version&publishingType=USER_MANAGED"
   ```

   It prints a deployment id. `USER_MANAGED` means that nothing is public yet
   ([Publisher API](https://central.sonatype.org/publish/publish-portal-api/)).
8. Forget the secrets, and end the Gradle processes that may remember them:

   ```sh
   unset ORG_GRADLE_PROJECT_signingKey ORG_GRADLE_PROJECT_signingPassword CENTRAL_USERNAME CENTRAL_PASSWORD
   ./gradlew --stop
   ```

9. In the Portal, wait until the deployment is validated, look through its files, then press **Publish**, or **Drop**.
10. Tag the commit the bundle was built from, which the script wrote down. Any `clean`, a rehearsal too, deletes that
    file, so do not run one before this step:
    `git tag "v$version" "$(cat build/central-bundle-$version.commit)" && git push origin "v$version"`.
11. When the files are served (it can take a while), check them as a consumer:
    `./gradlew -p consumer-check build -PfromCentral -PlibraryVersion="$version" --refresh-dependencies`.

## What `scripts/release-bundle.sh` does

1. Takes the signing variables out of the environment, so that the build and the tests do not see the key.
2. Refuses to start without a key, with changed, untracked or ignored files among the sources, without a changelog
   date that exists and is not in the future, or with texts that say "unpublished".
3. `./gradlew clean build`, then checks that the API checks and the tests of each module really ran.
4. `scripts/consumer-check.sh`: publishes into `build/repo` and builds [`consumer-check`](../consumer-check) from it,
   with R8, and runs the main path on the JVM before and after R8.
5. Builds the consumer again with the lowest Kotlin the README names.
6. Publishes once more, the only step that gets the key, and fails if any jar, AAR, POM or module file differs from
   the checked one. Verifies the signatures with `gpg`; without `gpg` it says that they are not verified.
7. Zips `build/repo` into `build/central-bundle-<version>.zip` and writes the commit next to it.

A key set in a `gradle.properties` file would be visible to the whole build; the script stops when it notices that.

`scripts/release-bundle.sh --unsigned` is a rehearsal without a key: it skips step 2 and the signatures. Central
refuses its bundle.

## Trying the consumer's HTTP transport on an emulator

`./gradlew -p consumer-check :jvm:run --args="serve 8899" -PlibraryVersion="$version"` starts the fake node. Sign and
install the release APK of `consumer-check/android`, then start it with
`adb shell am start -S -n consumer.app/.MainActivity --es rpcUrl http://10.0.2.2:8899` and read the screen or
`adb logcat -s consumer-check`.

## After changing the public API

`./gradlew updateKotlinAbi`, review the diff of `*/api/*.api`, and say in the changelog what it breaks.
