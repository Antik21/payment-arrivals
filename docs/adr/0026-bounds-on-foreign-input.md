# Bounds on what a node and a configuration may say

- **Size:** an answer over 2 MiB, counted after decompression, is `Malformed`. A page of 1000 signatures with memos
  measured 0.27 MB on devnet, a parsed transaction 10 KB. A longer page is asked for again in halves, by the scan and
  the refund search. A larger account is asked for again without its data (`dataSlice`): nothing that may receive money
  or be a mint is that large. A transaction over the limit leaves its order incomplete and its cursor below it.
- **Depth:** more than 64 levels of JSON is `Malformed`; the parser recurses and a deep answer ended the process.
- **Elements:** more than 100,000 JSON values is `Malformed`, counted before parsing. A page of 1000 signatures holds
  about 10,000. The worst answers within both limits peaked at 52 MiB of a 128 MiB JVM heap.
- **Per scan:** at most 500 transactions of histories are read, shared as in ADR 0025; the next scan goes on. With 250 accounts each and 100 recipient
  accounts gaining, 24 to 36 MiB stayed in use after a scan. The stored transfers are all loaded by every scan:
  their number is not bounded.
- **Accounts:** a transaction naming more than 256 is `Malformed`; instructions index accounts with one byte, and
  4,000 token balances needed over 512 MiB.
- **Slots and heights:** one far above the node's own slot is `Malformed` before it is stored or asked for again.
- **Repeats:** only `get…` requests may be repeated by OkHttp; a send is posted once, on a new connection.
- **Texts** of the node in errors are cut (500 characters), a listed signature longer than 88 is refused.
- **Time:** every call of `OkHttpRpcTransport` has a total limit, the client's or 15 s. A client with `callTimeout` 0
  gets the default: there is no way to wait for ever, since that holds a scan and its lock.
- **`Retry-After`:** negative or unreadable means none, more than 2 minutes means 2 minutes; checked where
  `RateLimited` is made. The HTTP-date form is ignored: it depends on two clocks agreeing.
- **Address of a node:** https, or http to this computer (`localhost`, loopback, `10.0.2.2` of an emulator). Over plain
  http anyone on the way could make an unpaid order look paid.
- **Bugs of others:** a `RuntimeException` of an OkHttp interceptor is reported as a failed request and an `Error` is
  thrown to the caller, because on OkHttp's thread either ends an Android process. What a custom `RpcTransport` throws
  besides `IOException` reaches the caller. `Retry-After` is removed from statuses other than 429 before OkHttp sees
  it: it failed on a number too large for it.
