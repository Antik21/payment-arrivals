package io.github.antik21.arrivals.rpc

/** What became of a sent transaction, as far as [RpcClient.transactionOutcome] can prove it. */
public enum class TransactionOutcome {
    /**
     * Not settled yet, ask again: the chain may still take it, a node sees it short of finality, or this node
     * cannot vouch for its absence. Do not build another and do not call it unsent. Sending the same signed bytes
     * again is harmless; after expiry the node refuses them, which is not an outcome either.
     */
    StillPossible,

    /** It succeeded and is finalized. */
    Landed,

    /** It is finalized as failed: nothing moved except the fee. */
    Failed,

    /** It never landed and never can. */
    DidNotLand,

    /**
     * The window in which an absence can be proven has passed, which says nothing about whether the money moved.
     * A later answer may still be [Landed] or [Failed] if a node that has this history is asked; until then a person
     * has to check the sending wallet's history.
     */
    Undetermined,
}
