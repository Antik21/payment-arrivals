# 37. What is published and how

2027-01-01. Accepted.

- Coordinates `io.github.antik21:payment-arrivals-{core,nfc,testing}`, one version and group in `gradle.properties`.
  The Kotlin packages stay `io.github.antik21.arrivals`. The shorter group is the namespace to verify on Central.
- Gradle's own `maven-publish` and `signing` plugins. The only configured repository is `build/repo`. A publishing
  plugin for Central would add a dependency and an upload task; the upload is one `curl` call of the
  [Publisher API](https://central.sonatype.org/publish/publish-portal-api/) instead, in [releasing](../releasing.md).
- Signing exists only when `signingKey` comes from outside. No key or credential is in the project.
- `scripts/release-bundle.sh` builds and checks without the key, then publishes again with it and compares every
  artifact: the key is not visible to the build and the tests, and what is signed is what was checked.
- The `javadoc` jar that Central [requires](https://central.sonatype.org/publish/requirements/) holds the HTML of
  [Dokka](https://github.com/Kotlin/dokka) 2.3.1 (8 December 2026, Apache-2.0). Its Javadoc format would show a
  Kotlin-only library ([ADR 0029](0029-compatibility-and-public-types.md)) as Java.
- `api` dependencies of `:core` are coroutines and OkHttp only, because `RpcClient` takes a `CoroutineDispatcher` and
  `OkHttpRpcTransport` an `OkHttpClient`. web3-solana and kotlinx.serialization are runtime dependencies.
