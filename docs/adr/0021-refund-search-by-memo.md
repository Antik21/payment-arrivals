# Finding a refund the wallet sent itself

Some wallets sign and send on their own, change the blockhash and return no signature. Without one,
`transactionOutcome` cannot be asked, and the app does not know whether the money left.

`RefundFinder.find` reads the history of the sender's token account and takes the signatures whose memo is exactly
`refundMemo(order, transferSignature)`. The memo is public, so it only picks candidates. A candidate counts when its
transaction succeeded, one Token program transfer of exactly the amount, authorised by the sender, goes from the
sender's associated token account to the destination's, and both balances changed by that amount. Balances alone
(ADR 0002) would also accept our money going to a third party while someone else pays the destination the same sum.
The instruction comes parsed in the same `getTransaction` answer, inner instructions included.

**One-sided by design.** A match shows that the money moved; its confirmation says how surely. No match shows
nothing: the refund may still land, the node may lack history, a wallet may replace the memo, pay from another account
or take a fee in the same token. The result type has no case that means "not sent", and a read that stopped early
says so and can be resumed, so a flood of forged memos slows the search but does not hide the refund for good.

**Incomplete is visible.** The cursor carries the newest slot seen and is sent as `minContextSlot`, so a lagging
node errs instead of ending the history. A transaction the node cannot give does not block older ones: it is named
in the result as unchecked. A node that has pruned history can still end it early, so a conclusion needs a search
from the newest.

**Cost.** One request per page of history and one per candidate, bounded in pages per call. Partial refunds of one
transfer share the memo, so the caller passes the signatures of all earlier ones. The earliest time should be the
block time of the refunded transfer: a device clock running ahead would hide the refund.
