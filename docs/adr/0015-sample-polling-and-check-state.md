# 15. Polling, and when an order counts as not checkable

2026-12-27. Accepted.

**Polling.** One poller per process, held by the request, history and details screens while they are started, and for
3 s after the last one lets go: a rotation or a step between screens does not cancel a round and start it over, which at
a slow node took the code away. A round scans every order: a paid or expired one can still receive a transfer. The pause
is 4 s, or 400 ms per order if that is longer. It doubles, four times at most and up to 60 s, only after a round that
brought no complete answer for any order, or in which the node limited the rate; never less than its `Retry-After`. One
address that always fails does not slow the others. "Check again" skips the pause. Open refunds are watched every 4 s
while the app is on screen (ADR 0014).

**A silent node while a request waits.** Nobody notices an answer that comes back: the pause under way runs out
first, and after a 75 s outage a payment showed 23 s late, after a longer one not within 65 s. So while the request
screen is open, the pause after a round that got **no answer at all** grows to 20 s instead of 60 s (25 s with the
spread). A node that answered with 429 or an HTTP error keeps the long pauses, so that an overloaded one is not
hammered; so do the history and details screens. Ten minutes for one order, without the spread, with 10 s for a round
against a silent node; requests are those of a node already verified:

| Node | Request screen open | No request open |
|---|---|---|
| Silent: rounds = requests | 21 (was 11) | 11 |
| 429, no `Retry-After`: rounds = requests | 13 | 13 |
| HTTP error: rounds, 3 requests each | 13, 39 | 13, 39 |

A silent node or a rate limit ends the scan at the first request; an HTTP error is met once for each address. The
freshness limits below do not change: a round that backed off already leaves 30 s.

**The phone's connection comes back.** `ConnectivityManager`'s default network with `NET_CAPABILITY_VALIDATED`
(`ACCESS_NETWORK_STATE`), behind `NetworkStatus`. Only the poller listens, and only while it polls. What the system says
on subscription is not a return. A return cuts the pause under way down to the one a round without failures has, 4 s for
up to nine orders, so a flapping network asks no more often than a working one. It starts no round, does not touch a
round in progress, and does nothing after a rate limit or an HTTP error. A rotation or a wake from sleep, which also cut
a pause, keep the same floor now, `Retry-After` included.

**What a stop does not reset.** The count of failed rounds and, after a rate limit, the earliest time of the next one
are kept while nothing polls: leaving the order screens and coming back asks at once, but not after a rate limit, where it
waits out the rest of the pause. Only "Check again" asks sooner. A rotation or a wake from sleep does not cut a
rate-limited pause.

**Spread.** Each pause is made longer by a random part of up to a quarter of it, five seconds at most, so that devices
started together do not keep asking a node together. It is only ever longer: the pauses above and `Retry-After` stay
floors. The limit of an answer is computed from the pause without it and needs no change: five seconds are well within
the 20 s it allows for a slow round. The refund watch pauses 4 to 5 s, still a dozen checks in the minute of proof.

**A round that throws.** A full disk or a bug in the store or a transport is a failed check of every order, with the
pause backed off; polling goes on, and a timeout thrown from inside does not end it either. One broken refund record
does not keep the others unasked, and a page that cannot be built says it could not be loaded. Every exception other
than an `IOException` or the loop's own cancellation goes to `Faults`: the log with its stack in a debug build, the
exception's class and place without messages in a release one.

**An `Error` is not survived.** It is not caught, and the app's coroutine handler passes it on to the thread's own, so
the app crashes. What is stored is safe at every step (ADR 0014), and a process that looked alive with a dead poller or
a refund form locked for ever would be worse.

**Could not check.** An order counts as not checkable after three failures in a row (`FAILED_AFTER`), or once
`CHECK_LIMIT` (30 s) has passed without a complete answer, whichever comes first. Then the code is hidden and the NFC
publication ends, because a payer who already paid would pay again. Counting failures alone was not enough: with a node
that accepts and never answers, a failure came only after the HTTP timeouts and the code stayed for minutes. One short
failure hides nothing: the last answer is kept and the screen says it is retrying.

An answer is stamped with the **start** of the round that got it. A round goes through the addresses one after another,
and even one unanswered call makes it end a call timeout after the answers it did get; a slow node adds more. A payment
may have arrived meanwhile. Stamped with the end, such an answer put "Waiting for payment" and the code back on screen
while the node was silent.

**Age** is measured with the time since the phone started, sleep included (`SystemClock.elapsedRealtime`). The wall
clock can be set: put back by the length of a pause, it made a ten-minute-old answer five seconds old. It decides only
expiry.

**How old a shown answer can be.** An order that a round answered may show that answer for the pause plus twice the
round (30 s of it at most: the rest of that round and the next one) plus 20 s, and never less than 30 s. That holds
whether or not other orders of the round failed, because their next answer is simply due later. It is at most 84 s for up
to nine orders, and grows by 400 ms for each further one. An order that failed keeps 30 s. After a round that backed off
the answered orders get 30 s too.

The price:

- A code and "Waiting for payment" may stand for up to that long after the payment arrived.
- One hanging address costs every round a call timeout and keeps the limit of the others long.
- A rate limited node can hide codes: the pause grows while the limit is 30 s.
- A request not checked yet has 30 s from its creation. Created while a slow round runs, it may lose its code until its
  own first answer.

The code can still be shown by a deliberate action.

**Calls end.** The app's HTTP client has a call timeout of 10 s (`nodeClient`). A scan stops at the first request that
gets no answer at all ([ADR 0022](0022-silent-node.md)), so a round against a silent node is about one timeout long.
Orders it did not reach count as failed in that round and keep their turn for the next.

**Check again** cancels a round in progress and starts a new one. What could not be checked turns into "checking" at
once, with no code until a complete answer.

An answer older than the limit with nothing polling since is checked anew before it is stated. That includes a phone
that fell asleep within the grace time: the pause it left is skipped. The request screen also computes its page again as
it comes back, before anything is drawn or published over NFC: what it held on leaving, and the first value of a shared
state flow, can be minutes old. An order reopened after
a restart offers no code until one complete check. A last answer is repeated only while the stored transfers are the
ones it came from, and never "awaiting" past the expiry.
