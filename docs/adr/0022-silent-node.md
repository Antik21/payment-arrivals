# A request nobody answered ends the scan

`Scanner` went on to the next address after a timeout. With a 10 s call timeout and a few orders one round took a
minute or more, and orders read before the node went silent were reported complete at its very end.

A request that got no answer at all (`RpcException.Unreachable` with no HTTP `status`) now ends the requests of the
scan, as a rate limit does. An error the node answered, an HTTP status included, concerns that request only.

With fallback nodes the scan ends only when every node was silent or limited (ADR 0025).

**A hanging transaction hides only itself.** Ending the scan is not enough: a `getTransaction` that is never answered
would be met first by every later scan, and nothing behind it would be read (older entries, the head behind a saved
position, later second reads). So the scanner remembers such signatures, in memory:

- where one is met again, in a history or a second read, it is not asked. It stays unread: its order is incomplete and
  it is kept as unread or, if not final, met again. The same signature under two addresses is one;
- after everything else, one of them is asked again, the longest waiting first. Any answer forgets it, and the next
  read examines it. A history listing it as failed forgets it too;
- at most 1000 are kept. A forgotten one costs one more scan when it is met.

**Fairness.** Only an address that was asked moves to the back of the queue; those not reached keep their turn. A scan
has three steps: status check, histories, the repeated question. A step that ended a scan goes after the others in the
next one, so a status check or an address that always hangs cannot shut them out. A lost transaction does not move its
step: it is remembered and will not be waited for there again. All of this is kept in memory only.

A second read that failed, for whatever reason, leaves the orders of that transfer incomplete. So does a stored,
unfinalized transfer whose status this scan did not learn: an error, a rate limit, no answer, a batch not reached, or
"unknown" from a node that is behind. It is still counted, so without this an order could read as checked while its
payment is gone. A finalized payment that covers the order stays paid either way.

Cost: while something hangs, every scan ends with one request that times out and is listed in `failures`, and the
history above an unread entry is read again each time, as for any entry that cannot be examined.

Rejected: skipping a signature for good (a payment could be lost), storing the list (it would need a schema change for
what one scan per signature restores), and asking several at once (each costs a timeout).

**Known limits.**

- A history page that always hangs keeps newer entries of that address unread: the unfinished read goes first.
- With more than 256 unsettled transfers (dropped ones stay among them), a status batch that always hangs keeps the
  later ones unchecked.
- A caller that cancels each scan before the client's timeout may never get past whatever hangs first: a transaction,
  an address or the statuses.

**Freshness.** A complete order is known as of the start of the scan at best. A caller stamps it with the time read
before the call.
