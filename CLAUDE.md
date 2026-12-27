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

**Safety**
- An unpaid order must never be shown as paid. When unsure, the state is `Unknown`.
- Devnet and test tokens only. The library never handles private keys.
