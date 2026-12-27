# 17. `androidx.test.ext` is excluded from the wallet adapter

2026-12-27. Accepted.

`mobile-wallet-adapter-clientlib-ktx` 2.2.1 declares `androidx.test.ext:junit-ktx` as a runtime dependency. It brought
`androidx.test:core` into the release app: three exported test activities and the `REORDER_TASKS` permission.
No class of the adapter's three libraries refers to it, and R8 reports nothing missing without it.

`sample/build.gradle.kts` excludes the group. **When a later version drops the dependency,** remove the exclusion and
confirm with `./gradlew :sample:dependencies --configuration releaseRuntimeClasspath` and the merged release manifest.
If an application of the library meets the same, it needs the same line.
