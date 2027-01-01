# 31. The application closes an order

2027-01-01. Accepted.

An order left out of `reconcile` turns its transfer into a stray, and a stray is offered as the payment of another
order with the same amount. Keeping every order for ever avoids that, and the store and each scan then grow for ever.
Forgetting the order's transfers is not enough either: when a history is read again, the payment that closed it comes
back, and shown as a further payment it would be refunded for goods that were sold.

**Contract.** `Scanner.close(orders, seen)` for orders with nothing left to settle. `seen` is the reconciliation the
application decided that on. The reference of each closed order and the signatures of its transfers in `seen` are
remembered, and the stored transfers and positions are deleted. The reconciler never offers a transfer under such a
reference to anybody: those not remembered are `closedPayments`, and an open order that the same transaction names is
`Ambiguous`. A transfer that an open order is also named by is not deleted. A transfer naming several closed orders
is one `ClosedPayment` with all their references: one entry per reference would be refunded once each.

The same orders go to `scan` and to `reconcile`: all that are not closed, paid and expired ones too.

**Refused**, with nothing changed (`CloseRefusal.Reason`): a transfer that is only `Confirmed`, and a result that does
not show what the store holds under the reference: the same transfers, each with the same recipient, asset, amount,
confirmation and block time. A payment a scan stored after the result was computed was never seen, and one seen only
`Confirmed` can have finalized with another amount: neither must be remembered as settled. Transfers counted by an
earlier close are not compared.

A `Dropped` transfer does not hold an order open, or one whose payment vanished could never be closed. It stays stored
and is asked about; should it return, it is a `ClosedPayment`. Its notice stays until `acknowledge` (ADR 0032).

**The record outlives the format.** It is the keys `closed:<reference>` and `closed:<reference>:<signature>`; their
values are not read for it. Every later release must read these two forms, whatever else changes. They are written
first, in a write of their own, and only then is anything deleted: a close cut short is done again. They are the one
thing that grows with the number of orders.

Closing an order again, with a result that shows its later transfers, settles them: they are remembered too.

A `ClosedPayment` is a transfer the application had not seen when it closed the order. That is not proof of a second
payment: an order closed as expired may have been paid in time by a transfer read only later.

Rejected: passing closed orders to `reconcile` (the application keeps the list, and forgetting one is silent);
deleting transfers by age (an old payment could be offered again); remembering whatever the store holds at the time of
closing (a payment stored a moment earlier would never be shown); refusing orders that are `Unknown` (a transaction no
node serves would keep an order open for ever).
