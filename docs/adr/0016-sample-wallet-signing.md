# 16. The wallet signs; it sends only if it cannot do otherwise

2026-12-27. Accepted.

Mobile Wallet Adapter `clientlib-ktx` 2.2.1. In the specification `sign_and_send_transactions` is mandatory and
`sign_transactions` optional and deprecated.

MWA 1.x has no list of features, and there `sign_transactions` is the mandatory method. The library turns the old flags
into names without a namespace, or into an empty list; an empty list can also be a 2.0 wallet with no extras, so a
`method not found` answer to signing is followed by sign and send in the same session.

If the wallet lists `solana:signTransactions`, or is such a legacy wallet, the app asks it to sign only: it checks that the answer is the built
message with one signature, stores the signature and sends the bytes itself, so it can ask about them and repeat them.
Otherwise it uses sign and send and stores the returned signature at once. Such a refund is never proven lost
(ADR 0014), and a missing answer is `Undetermined`.

The account that answers must be the order's recipient. A declined request closes the record; silence after the
request was made does not. The identity is the repository address, without an icon.

**Open.** The identity is not backed by a Digital Asset Links statement, so a wallet may show it as unverified.
No real wallet has been tried.

**Authorization.** One `MobileWalletAdapter` is kept while the process lives: the library stores the `authToken` it was
given on the instance and offers it with the next session. The token is never written anywhere. It is dropped when the
receiving address or the signing account is not one of its accounts, when the wallet refuses it (then the app authorizes
once more, if nothing was asked yet), after a wrong account, and on "Connect wallet", which is a choice of account.

