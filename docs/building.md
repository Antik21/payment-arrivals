# Building

## Requirements

- JDK 21 to build. `:core` and `:nfc` are compiled for Java 17.
- Android SDK with platforms 37 and 37.1. Gradle configures all modules, so set `ANDROID_HOME` also for `:core` tasks.
- `:nfc` and `:sample`: Android 8.0 (API 26) or newer. The sample targets API 36.
- `:core` brings OkHttp and kotlinx.coroutines into your API. It also uses kotlinx.serialization and
  `web3-solana` inside.
- Exact versions are in [`gradle/libs.versions.toml`](../gradle/libs.versions.toml).

## Commands

```sh
export JAVA_HOME=/path/to/jdk-21
export ANDROID_HOME=/path/to/android-sdk
```

| Command | What it does | Run on 2027-01-01 |
|---|---|---|
| `./gradlew :core:build` | compile, unit tests, Android Lint, ktlint, file length | passed |
| `./gradlew :core:localNetworkTest -Psurfpool=/path/to/surfpool` | payment and refund scenarios on an offline [Surfpool](https://docs.surfpool.run) node | passed, Surfpool 1.12.0 |
| `./gradlew build` | everything, debug and release, public API check | passed |
| `scripts/consumer-check.sh` | publishes into `build/repo` and builds [`consumer-check`](../consumer-check) from it | passed |
| `./gradlew updateKotlinAbi` | rewrites `*/api/*.api` after a change of the public API ([ADR 0035](adr/0035-public-api-check.md)) | passed |
| `scripts/release-bundle.sh --unsigned` | rehearsal of a release, uploads nothing ([releasing](releasing.md)) | passed |
| `./gradlew :sample:installDebug` | installs the sample on a connected device or emulator | passed on an API 36 emulator with `adb install` |

To use the sample: enter or connect a receiving address, create a request, and pay it from a wallet set to devnet
with Circle's devnet USDC. The request is offered as a QR code and over NFC. A refund needs a Mobile Wallet Adapter
wallet on the same device, with devnet SOL for the fee. No real wallet has been tried yet.
To run against a local node instead, see [architecture](architecture.md#running-against-a-local-node).

## Use it from a checkout

`./gradlew publishAllPublicationsToBuildDirectoryRepository` publishes into `build/repo`. Add that directory as a Maven
repository of your project. [`consumer-check`](../consumer-check) does that.

What your project needs ([ADR 0036](adr/0036-lowest-kotlin-and-jvm.md)):

- Kotlin 2.1.0 or newer on the JVM; 2.2.10 or newer for Android, tested with Android Gradle plugin 9.4.1 only.
- Java 17 or newer.
- `kotlin-stdlib` 2.3.20 or newer comes in at runtime, through kotlinx.serialization.
- `compileSdk` 37 or newer with `payment-arrivals-core`, because OkHttp's Android artifact asks for it.
- No R8 rules of your own ([ADR 0038](adr/0038-no-shrinker-rules.md)).

## Versions

Before 1.0 a minor version may break source or binary compatibility, and the [changelog](../CHANGELOG.md) says how;
a patch version does not. From 1.0 versions are semantic. All modules share one version. The API is for Kotlin and is
not designed for Java ([ADR 0029](adr/0029-compatibility-and-public-types.md)).
