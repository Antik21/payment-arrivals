# 36. Language and API 2.2, standard library 2.2.21, JVM 17

2027-01-01. Accepted.

The published modules are compiled with Kotlin 2.4.10, `languageVersion` and `apiVersion` 2.2, and declare
`kotlin-stdlib` 2.2.21. The bytecode is for Java 17.

- Without this, the metadata and the declared standard library would be 2.4, which a compiler reads only from 2.3 on.
- A JVM compiler reads metadata up to one version ahead of its own, by default but
  [without a guarantee](https://kotlinlang.org/docs/kotlin-evolution-principles.html).
- 2.2.21 is what we declare, **not what a consumer runs with**: `kotlinx-serialization-core` 1.11.0, a runtime
  dependency, raises it to 2.3.20. serialization is not downgraded for this.
- OkHttp 5.5.1 asks for 2.1.21 in its POM; its Gradle metadata also lists 2.2.21, and coroutines 1.11.0 asks for
  2.2.20. So a lower number of ours would not lower what Gradle resolves.
- 2.2 is not deprecated by the 2.4 compiler, so the build keeps `allWarningsAsErrors`.

`kotlin-stdlib` in a consumer with an older Kotlin, from `consumer-check:jvm` with 2.1.0: 2.2.21 on the compile
classpath, 2.3.20 on the runtime classpath. A consumer gets the newer of its own version and
2.2.21 to compile with, or 2.3.20 at runtime.

Measured with `consumer-check` against the local repository:

| Consumer | Result |
|---|---|
| JVM, Kotlin 2.0.21 | fails: metadata 2.2.0, expected 2.0.0 |
| JVM, Kotlin 2.1.0, 2.1.21, 2.2.0, 2.3.0, 2.4.10 | builds and runs, before and after R8 |
| Android, AGP 9.4.1, Kotlin 2.2.10 | builds with R8 |

The Android plugin 9.4.1 raises an older Kotlin to 2.2.10 by itself, so 2.2.10 is the floor there. Older Android
plugins are not tested. `compileSdk`: 37 for `payment-arrivals-core`, which OkHttp's Android artifact requires. `payment-arrivals-nfc` declares
31 (`aarMetadata`), checked with an application that has only it; without that the AAR would ask for the 37 it was
built with.

A dependency update can raise these floors: run `consumer-check` with `-PconsumerKotlin=` before a release.
