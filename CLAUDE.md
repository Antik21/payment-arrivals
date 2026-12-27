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

**Safety**
- An unpaid order must never be shown as paid. When unsure, the state is `Unknown`.
- Devnet and test tokens only. The library never handles private keys.
