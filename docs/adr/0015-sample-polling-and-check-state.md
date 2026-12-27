# 15. Polling, and when an order counts as not checkable

2026-12-27. Accepted.

**Polling.** One poller per process, held by the request, history and details screens while they are started. A round
scans every order: a paid or expired one can still receive a transfer. The pause is 4 s, or 400 ms per order if that is
longer; failures double it up to four times; 60 s at most, and never less than the node's `Retry-After`.
"Check again" skips the pause. Open refunds are watched every 4 s while the app is on screen (ADR 0014).

**Could not check.** An order counts as not checkable after three failures in a row (`FAILED_AFTER`), or once
`CHECK_LIMIT` (30 s) has passed without a complete answer, whichever comes first. Then the code is hidden and the NFC
publication ends, because a payer who already paid would pay again. Counting failures alone was not enough: with a node
that accepts and never answers, each failure took the full HTTP timeouts and the code stayed for minutes. One short
failure hides nothing: the last answer is kept and the screen says it is retrying.

The limit is stretched where an answer is simply due later: to the pause plus the last successful round (30 s of it at
most) plus 20 s, if that is more than 30 s. A slow node or a long history is then not taken for a silent one. A clock
set back counts as time passed. The code can still be shown by a deliberate action.

**Calls end.** The app's HTTP client has a call timeout of 10 s (`nodeClient`). A round makes several calls one after
another, so a round against a silent node is still long; the limit above does not wait for it.

**Check again** cancels a round in progress and starts a new one. What could not be checked turns into "checking" at
once, with no code until a complete answer.

An answer older than the limit with nothing polling since is checked anew before it is stated. An order reopened after
a restart offers no code until one complete check. A last answer is repeated only while the stored transfers are the
ones it came from, and never "awaiting" past the expiry.
