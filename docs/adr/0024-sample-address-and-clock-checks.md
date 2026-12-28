# 24. What the sample checks before it trusts an address or the clock

2026-12-28. Accepted. Builds on [ADR 0023](0023-address-kind-and-cluster-time.md).

**A typed address** is proposed only when the node says it is a wallet. A node that cannot say means no: money sent to a
token account, a mint or a program cannot be spent, and trying again costs little. Editing the text ends the check.

**An address from a wallet app** asks no node: it only must not be what `offlineAddressKind` already names, a known
program, a sysvar or the incinerator. An address off the curve is not caught there; a wallet signs with a key, so it
does not hand one out. Typed and saved addresses are tried offline first.

**A saved address** is judged when a request is created, not at start-up: nothing is stored about the judgement and no
screen waits for it. The request is refused when the address is certainly not a wallet. A silent node does not stop it.
Orders created before keep their address, and their codes can still be shown.

**The clock** is warned about, never blocked on: the chain's clock is an estimate that can drift by itself, and a phone
with the right time must not be stuck. When the phone and `clusterTime` differ by more than 5 minutes, the first tap
creates nothing and shows both times and what may go wrong; the next one, "Create anyway", creates. The button takes
no tap for a second, so a double tap does not confirm. The confirmation is for the difference shown (within a minute)
and for this visit of the screen; a check that finds the clocks agreeing drops it. Node checks get 2 seconds together,
and an unanswered one is skipped.
