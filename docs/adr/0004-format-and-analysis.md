# 4. ktlint for formatting, Android Lint and compiler warnings for analysis

2026-12-27. Accepted.

`check` runs ktlint 2.0.0 (MIT, released 2026-12-07, built on Kotlin 2.5.0, so it reads 2.4.10 sources) through its
command line, without a third-party Gradle plugin. Its Maven group is `io.github.ktlint.core`.
Static analysis is Android Lint 9.4.1 with warnings as errors, and `allWarningsAsErrors` in the Kotlin compiler.
Lint's new-version checks are off, so that someone else's release cannot break the build, and `TrulyRandom`, which
concerns Android before 4.4.

detekt was not taken: the newest stable release, 1.23.8, is built for Kotlin 2.0.21, and only alphas support 2.4
(https://detekt.dev/docs/introduction/compatibility). Lint checks less on a plain JVM module than detekt would.
Revisit when detekt 2.0 is stable.
