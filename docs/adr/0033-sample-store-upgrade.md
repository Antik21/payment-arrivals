# 33. The sample upgrades to the opaque store without losing orders or refunds

2027-01-01. Accepted. Follows ADR 0028.

**Schema 2.** Orders, refunds and notices are kept as they are. The transfer and history tables are dropped: their
content cannot be written in the library's format, so the histories are read again. The library's entries are one
key/value table with binary key comparison.

**Until they are read**, no order is complete: a paid one shows "checking", then "could not check", never unpaid, and
offers no new code once expired. A refund record whose payment is not read is still shown on its order, with what can
be said about an open one; no new refund can start there. The record is keyed by signature and recipient, so a payment
read again takes its refunds back and they are counted before any other.

**Disappeared transfers.** The library reports them until they are acknowledged (ADR 0032). The app stores the
notice, shows it and only then calls `Scanner.acknowledge`; its own copy leaves when the transfer counts again. The
app keeps no list of what it has shown before finality.

**The one gap of the upgrade.** A payment shown as confirmed, not yet final, by the previous version and cancelled
before this version first read it is not announced: its order may look awaiting or expired, without a warning.
Accepted for a devnet demo, the window is the seconds to finality. Rejected: a second mechanism in the app for the rows
of one upgrade.

**Rows that are no signature.** The app keeps signatures as text and parses them where the library needs one. None
stops the app.

- A refund record whose transfer signature is damaged names no payment, so it counts against every payment of its
  order: no amount is proposed, and another refund needs a yes given to a dialog that names the record's amount and
  state. Its history cannot be searched.
- A refund record whose own signature is damaged counts as unsigned. A landed one takes back the equal transaction
  found under its memo, amount and destination, so that the money is not counted twice. It takes it only if no open or
  stated record fits too: in doubt the returned sum may come out too large, never too small.
- A damaged notice is not shown.

Damaged amounts, states and addresses are not guessed at: the refunds then cannot be read, and the app says so.

**A notice that cannot be written** (a full disk) is shown all the same, with a warning; it is not acknowledged, no
order counts as checked, and what is stored stays on screen.

**Another network.** A store filled on another cluster (`StoreClusterException`) is not retried and not deleted: the
app shows one screen saying so.

**Cost.** A payment whose history no node has any more stays "could not check", and so does its order.
