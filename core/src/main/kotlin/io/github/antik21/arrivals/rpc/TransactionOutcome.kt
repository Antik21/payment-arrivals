package io.github.antik21.arrivals.rpc

/** What became of a sent transaction, as far as [RpcClient.transactionOutcome] can prove it. */
public enum class TransactionOutcome {
    /** The chain may still take it. Send the same signed bytes again or ask later. */
    StillPossible,

    /** It succeeded and is finalized. */
    Landed,

    /** It is finalized as failed: nothing moved except the fee. */
    Failed,

    /** It never landed and never can. */
    DidNotLand,

    /**
     * Nothing can be proven, which says nothing about whether the money moved. Asked too long after the blockhash
     * died, this stays the answer: a person has to check the sending wallet's history by hand.
     */
    Undetermined,
}
