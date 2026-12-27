# 5. The Solana SDK stays behind the library's own types

2026-12-27. Accepted.

The public API has its own `Address`, and refunds are returned as serialized bytes, so `web3-solana` is an
implementation dependency and can be replaced. It derives program addresses and serializes transactions.

Two things are written here because the SDK lacks them: the idempotent token account creation instruction, and the
ed25519 curve test that keeps refunds from going to a program or a token account. The cost of the latter: a wallet
that is itself a program address, such as a multisig, cannot be a refund destination.
