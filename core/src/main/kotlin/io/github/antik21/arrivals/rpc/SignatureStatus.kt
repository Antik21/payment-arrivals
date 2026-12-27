package io.github.antik21.arrivals.rpc

/** What a node knows about a transaction signature. Only [Finalized] and [Failed] can no longer change. */
public enum class SignatureStatus {
    /**
     * The node has no record of it. This does not mean it will never land: see
     * [io.github.antik21.arrivals.refund.RefundTransaction].
     */
    Unknown,

    /** Processed or confirmed, successfully or not. A fork can still drop it or change its outcome. */
    Pending,

    /** It succeeded for good. */
    Finalized,

    /** It failed for good: nothing moved except the fee. */
    Failed,
}
