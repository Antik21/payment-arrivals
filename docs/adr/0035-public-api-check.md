# 35. The public API is checked against dumps in the repository

2027-01-01. Accepted.

`core/api`, `nfc/api` and `testing/api` hold the public API. `checkKotlinAbi` compares them and is part of `check`;
`updateKotlinAbi` rewrites them.

- `:core` and `:testing` use `abiValidation()` of the Kotlin Gradle plugin. It is
  [experimental](https://kotlinlang.org/docs/gradle-binary-compatibility-validation.html) in Kotlin 2.4.10 and needs an
  opt-in; a change of its DSL breaks the build script, not the library.
- `:nfc` cannot: with the Kotlin support built into the Android Gradle plugin 9.4.1, `abiValidation()` registers its
  tasks but connects neither the compiled classes nor the dump directory, and they fail.
- For `:nfc` the two task classes of
  [binary-compatibility-validator](https://github.com/Kotlin/binary-compatibility-validator) 0.18.2 (2 September 2026,
  Apache-2.0) are registered by hand, under the same task names. Its plugin is not applied. A failed check of
  `:nfc` advises `apiDump`: the task here is `updateKotlinAbi`.
- The tool is marked Alpha and is in maintenance mode. It is accepted because it is JetBrains' own predecessor of the
  built-in check, writes the same format, and only reads class files at build time: nothing of it is shipped. It
  needs ASM 9.11.1 (BSD-3-Clause) and `kotlin-metadata-jvm` on the task's classpath.

Not chosen: wiring the internal task class of the Kotlin plugin to the Android classes, which any update may change;
moving `:nfc` to another Android plugin for the sake of a check.

**What the check does not see.** The dumps hold JVM signatures. A change of nullability, of the result type of a
`suspend` function, or of a type argument (`List<Address>` to `List<String>`) leaves them as they were, and a value
class can appear as the type it wraps. Each of these breaks callers. Before a release somebody reads the diff of the
public declarations in the sources ([releasing](../releasing.md)).

Revisit when the Kotlin Gradle plugin supports Android libraries of this kind.
