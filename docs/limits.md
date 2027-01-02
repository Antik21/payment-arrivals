# Known limits

## Finding nothing is not proof

- A node with a short or damaged history can answer with less than happened. The library cannot tell that from a
  complete history, so a payment it has never seen may stay unseen.
- `RefundSearch.NothingSeen` does not mean a refund was not sent.
- `TransactionOutcome.DidNotLand` can be proven only for about a minute after the blockhash expires. Later the
  answer is `Undetermined` and a person checks the wallet. A node stuck as a whole may answer `StillPossible`
  for as long as it is stuck.
- The sample app asks about a refund only while it is on screen (ADR 0027): left right after signing, it may no longer
  be able to prove that the refund was not sent, and the person settles it.
- The reasoning assumes an Agave-like RPC node with the usual status cache, not a service with its own index.

## Nodes

- A node can answer falsely within the protocol: the library checks which cluster it says it serves, not what it says
  about transactions. Use nodes you trust, over https.
- A node whose history begins after an order was made and after the last complete read cannot complete it: payments
  it lists count, otherwise the order stays `Unknown` and the failure says where the history begins. The same happens with a
  node that lacks `getFirstAvailableBlock` or `getBlockTime`.
- That check trusts one address to be one history. Public addresses are often balancers over several backends:
  if they keep different amounts, or a ledger has holes, a payment can still be hidden. So can a device clock more than an hour fast when the order is made.
- Surfpool names the slot it started at as its first block, so on it an order made within an hour of the start stays
  `Unknown` until paid. `solana-test-validator` names slot 0.
- If no node answers `getSignatureStatuses`, long reads cannot finish and orders stay `Unknown`.
- A node that refuses after a few requests in each scan has to allow three of them, up to five if it no longer keeps
  its first block, six while a vanished payment is stored, and one more with fallback nodes; with fewer, payments are not found
  or orders never complete ([ADR 0025](adr/0025-fallback-nodes.md)).
- A node that answers slowly, but within the call timeout, makes a scan long: only silent ones are bounded.
- An `RpcTransport` of your own has to limit time and size itself.
- One scan reads at most 500 transactions of histories, shared between them, so a long backlog takes several scans.
  A new payment is seen at once; the order is complete when the backlog is read.
- A transaction that a node lists and cannot serve is asked for in every scan and keeps that history incomplete until
  a node serves it or the order is closed.
- Every scan loads everything stored. `Scanner.close` removes what an order no longer needs.
- A `ScanStore` that fails, for example on a full disk, makes `scan` throw; payments are read again next time.

## Payments and refunds

- A transfer without the order's reference is never attached to an order automatically.
- A history that grows faster than the node lets it be read never completes; its order stays `Unknown`.
- A transaction version newer than 1 leaves the order `Unknown`. The first read of a token account walks its
  whole history.
- The payer is known only in the simple case. With an exchange, a program or a sponsored fee, ask for an address.
- A wallet that is a program address, such as a multisig, cannot be a refund destination.

## Wallets that send themselves

Some wallets sign and send on their own, may replace the blockhash and may
return no signature. Then `transactionOutcome` cannot be used. `RefundFinder` searches by memo: a match proves
that the money moved, no match proves nothing. The recorded block height may not bound when such a transaction
can still land.

## NFC

- Only Android phones with host card emulation (HCE) can offer the tag.
- The payer's wallet must open `solana:` from a tag (`NDEF_DISCOVERED`). An iPhone does not.
- The tag can be read while the screen is on and the device unlocked, also when your app is in the background,
  until you close the publication.
- Another app that emulates an NDEF tag may cause a system chooser.

## Not tested with real readers and wallets

- No real reader and no real wallet has opened the NFC request.
- No real wallet has signed a refund through Mobile Wallet Adapter.
- Scanning the sample's QR code with a real camera is not recorded as checked.
- What was checked and what was not is in the [test report](test-report.md).

## Local network tests

They cannot show everything a public cluster does, for example the stage between `confirmed`
and `finalized`. See [ADR 0012](adr/0012-local-network-tests.md).

## Sample app

It does not show transfers without a reference and cannot delete single orders. It never closes orders:
with about 40 or more old ones on a rate-limited public node, a new order often shows "could not check"
([ADR 0034](adr/0034-sample-keeps-orders-open.md)).
