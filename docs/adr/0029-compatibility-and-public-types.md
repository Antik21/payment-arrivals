# 29. What the public API promises

2027-01-01. Accepted. Replaces ADR 0009.

Versions before 1.0 promise no binary compatibility: a minor version may break, and its changelog entry says how.
A patch version before 1.0 does not break.
From 1.0 versions are [semantic](https://semver.org): only a major version breaks, and a new parameter comes as an
additional overload. The API is shaped so that 1.0 can. All modules share one version.

- **Outside the promise:** `storeEntries` and `@InternalStoreApi` of `:core`. They exist for `:testing` and may change
  in any version, so **`:core` and `:testing` must be the same version**. The publication of `:testing` requires exactly
  its own version of `:core`.
- **Data classes** only for simple values that will not grow: `TokenAmount`. Everything else is a plain class with
  `equals`, `hashCode` and `toString`: a new property of a data class changes `copy` and `componentN`.
- **Hierarchies that may grow** are abstract classes with an internal constructor, so the compiler demands an `else`:
  `RpcException`, `Issue`.
- **Enums that may grow** stay enums: `AddressKind`, `RefundException.Reason`, `MintException.Reason`,
  `CloseRefusal.Reason`. A new value is
  announced in the changelog. An `else` is advised, not required: under `-Werror` a `when` that already names every
  value and has an `else` fails with `REDUNDANT_ELSE_IN_WHEN`.
- **Closed types**, where an application should decide every case: `OrderStatus`, `Confirmation`,
  `TransactionOutcome`, `RefundSearch`, `Asset`. A new case there breaks callers on purpose and is released as such.
- **`RefundException` is sealed**, with `AddressRequired` and `NotRefundable`: they are the two things an application
  can do, ask for a wallet or stop. A further cause is a new `Reason`, never a new subclass, which would need a new
  major version.
- **Values that are easy to swap** have their own type: `Signature`, a value class, and `AlreadyRefunded`, a plain
  class, which may grow.
- **What is thrown.** Trouble with a node or the chain is part of the result of `Scanner.scan` and `RefundFinder.find`.
  A mistake of the caller, a failure of the store and `StoreClusterException` are thrown.
- **java.time** stays: `:core` is a JVM library, Android has it from API 26, and `kotlin.time` has no calendar type a
  stored order or a block time would need beyond `Instant`, which would put two `Instant`s in one application.
- **OkHttp** comes with `:core`, not as a separate artifact: it is one dependency that nearly every Android
  application has already, and `RpcTransport` replaces it for one that wants another client.
- **Kotlin only.** The library is not designed for Java.
- **Dispatcher.** `RpcClient` takes it; the scanner and the refund classes use the client's.
- **toString** shows no node URL beyond its origin, no response body, no transaction bytes and none of an order's
  texts. No message repeats refused input or the text of another library's exception.
- **Stored strings** are versioned (ADR 0028). An unreadable one costs reading again, never a crash. The keys that
  record closed orders are the exception: every later release reads them (ADR 0031).
