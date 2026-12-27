# 11. A refund destination is never guessed

2026-12-27. Accepted.

The owner of a debited token account need not be the person who paid: an exchange, a swap pool or a market maker
sends from its own accounts, and a refund there is lost to the payer.

`payer` is set only when the debited accounts of the mint have one owner, the same before and after the transaction,
and that owner is the only signer. The builder uses it only for a transfer that carries the order's reference.
Otherwise the application asks the payer for a wallet.

The cost: a payment whose fee a relayer or wallet service sponsors has two signers, so it needs an address. So does a
payment that closes the payer's token account.

**Whatever names the destination**, payer or application, it must be able to own the money. The mint, the order's
reference, program ids and sysvars are refused outright; otherwise the account is read, and only an address with no
account or a System account without data passes. A token account made from a key pair is on the curve, so only reading
it tells. If the node cannot say, nothing is built. Cost: a smart-wallet address, and a wallet the node does not know
to be something else yet, are judged by what exists now; the person still has to confirm the address.
