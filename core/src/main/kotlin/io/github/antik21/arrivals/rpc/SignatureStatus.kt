package io.github.antik21.arrivals.rpc

/** What a node that knows a signature says about it. Only [Finalized] and [Failed] can no longer change. */
internal enum class SignatureStatus {
    Pending,
    Finalized,
    Failed,
}
