# Judging a receiving address, and the chain's clock

**Address.** The sample accepted the shop's own token account as the receiving wallet; money went to a token account
of a token account, for which nobody can sign. `RpcClient.addressKind` says what is there. Only `Wallet` is safe: on
the curve, with no account or a System account without data. An address off the curve is never `Wallet`, also when
empty, since a token account not yet created looks so. Known programs and sysvars are answered without the node.
Refunds use the same facts (ADR 0011). Cost: a smart wallet at a program address cannot be a receiving address, and
an empty on-curve address is taken on trust.

**Time.** A phone two hours behind made a payment in time look late: `expiresAt` comes from the device and block times
from the chain. `RpcClient.clusterTime` reads the Clock sysvar, one request, so an application can warn before it
creates an order. The clock is the validators' stake-weighted estimate, which may lag or lead real time within drift
bounds. On devnet it was 0.3 to 1.1 s behind an NTP-synchronised machine (eight samples, 2026-12-28).
The reconciler still compares the two clocks as given; it does not correct either.
