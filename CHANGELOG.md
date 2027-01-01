# Changelog

Versions and what they may break: [ADR 0029](docs/adr/0029-compatibility-and-public-types.md).

## 0.1.0 - Unreleased

First version. Not published anywhere yet.

`payment-arrivals-core` (Kotlin/JVM):

- Builds and parses Solana Pay transfer request URIs with exact amounts.
- Finds transfers by an order's reference and on the receiving token account, and computes what arrived from token
  balance changes.
- Reconciles orders with transfers: awaiting, expired, paid in part, paid, unknown; reports overpayment, duplicate,
  late, wrong asset and ambiguous payments, and transfers that no order can claim.
- Closes settled orders.
- Builds an unsigned refund of a finalized transfer, tells what became of a sent one, and searches for a refund by memo.
- Tells what is behind an address and reads the chain's clock.
- Talks to your RPC node over OkHttp or your own `RpcTransport`, with fallback nodes. Holds no keys.

`payment-arrivals-nfc` (Android): offers a request URI as a read-only NFC Type 4 tag.

`payment-arrivals-testing` (Kotlin/JVM): `checkScanStore`, `observedTransfer`, `fillScanStore` and `testSignature`.

Limits are listed in the [README](README.md#known-limits).
