# Code rules

Applies to everyone who writes or reviews code here. The contract is `docs/architecture.md`.

**Structure**
- UI, logic and data are separate. Logic knows nothing about Android; the RPC transport, storage, clock and blockchain SDK sit behind interfaces so they can be replaced and faked in tests.
- Screen state flows one way: event, processing, new immutable state.
- No layers or abstractions "for later".

**Size**
- Code files up to 400 lines, checked by the build. Split by meaning, not to satisfy the counter. An exception needs a written reason in the review. Generated files do not count.

**Documentation**
- Public library API has KDoc: what it guarantees, what it refuses, errors, units, threading. Do not restate the name.
- README: what it is, build, run, verify, a complete usage example that is compiled as part of the build or tests.
- `docs/adr/`: a short record for every important decision and its reason.
- Documents change together with the code.

**Comments**
- Only a non-obvious reason or a hidden trap, two lines at most. If code needs a comment to be understood, first improve names and structure.

**Stack**
- Kotlin, Compose, Material 3, coroutines and Flow. Versions live in `gradle/libs.versions.toml`, exact.
- Before adding a library check its official source: latest stable version, release date, maintenance, licence. No alpha or beta without a recorded reason. Do not add a library for something trivial.

**Design system (sample app only, minimal)**
- One package with colours, typography, spacing, shapes and shared components, made before the screens. Screens take values only from it.
- Light and dark themes, large font, contrast, TalkBack. Components have previews. Its own look, not the default theme.

**Quality**
- Tests for logic and for the main user scenario. Formatting, static analysis and lint are part of the build. New warnings are not suppressed without a reason.
- No secrets, keys or personal data in code, logs or git.

**Testing** (risks and scenarios: `docs/test-plan.md`)
- Before writing a feature, add its main risks to the test plan: where money, data or trust can be lost. Every risk has a check.
- Check at the cheapest level where the defect is visible: unit, integration, emulator, phone.
- Cover limits, network errors, retries, partial answers, rotation, background and killed process. Parsers of foreign data and calculations also get random input and general properties.
- Prove a test of an important rule by breaking the rule in a copy. A found defect gets a failing test first, then the fix.
- Fix a flaky test or remove it with a reason. Never rerun it until it passes.
- The main scenario is automated on the project's own emulator and repeated on the release build and on a real phone before anyone is shown the build.
- Somebody who did not write the code tries to break the finished build.
- Phones are personal and shared: address them by serial, check that they are free, install and remove only this app, do not touch other data or settings.
- Unit tests run on every change, the full set before a commit to `main`. Nothing is "done" without `docs/test-report.md`, which also lists what was not checked. No open serious defects.

**Library** (`:core`, `:nfc`; basis: https://kotlinlang.org/docs/api-guidelines-introduction.html)
- `explicitApi()` and as little public API as possible. No internal state and no types of other SDKs in it.
- `data class` only for simple values that will not grow. Other models are plain classes with `equals`, `hashCode` and `toString`.
- Copy arrays and mutable collections on the way in and out. Check arguments in the constructor, not at the first request.
- A caller's mistake is `IllegalArgumentException`. A state of the network or the chain is the library's own error type, with a reason that code can tell apart without reading text.
- `suspend` functions are safe to call on the main thread: the library moves heavy work away itself, and the dispatcher can be passed in. Cancellation is never swallowed.
- What the application must store is an opaque string with a format version, not a set of internal fields.
- Make a dangerous misuse impossible through the API rather than warn about it in the README.
- The public API dump is in the repository and checked by the build (`abiValidation`).
- Before the first release: version, changelog, compatibility policy, POM, sources and documentation in the artifacts, lowest supported Kotlin and JVM.
- A small separate project takes the library from the local Maven repository and builds, with R8 too.
- Nothing is published without the owner's explicit yes.

**Resilience**
- Money is never lost or sent twice, the app never crashes, and in doubt it says that it could not check.
- The intent and the signed bytes are stored before sending. A retry sends the same bytes; a new signature needs proof that the earlier one failed.
- "Not found", a timeout or an error never means "not paid" or "not sent".
- After a killed process or a reboot an unfinished operation continues from what was stored.
- A node's answer is foreign data: limit its size, check numbers, dates, headers and the cluster.
- Every request has a total timeout. Reads are retried with growing, randomised pauses; `Retry-After` is respected up to a cap.
- Node addresses are configurable, with a fallback. Each node's cluster is checked separately. A lagging node does not take back what is known.
- Without a connection stored data stays visible, with the time of the last check.
- Tests include a silent, slow, lagging and lying node, 429, a cut after sending, garbage and huge answers, a process killed at every step that moves money, a wrong clock and a full disk.
- What cannot be protected is listed in the README under known limits.

**Safety**
- An unpaid order must never be shown as paid. When unsure, the state is `Unknown`.
- Devnet and test tokens only. The library never handles private keys.
