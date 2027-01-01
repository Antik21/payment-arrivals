package io.github.antik21.arrivals.rpc

import java.io.IOException
import java.time.Duration

/**
 * Why the node could not be relied on. None of these say anything about whether a payment exists.
 *
 * Later releases may add subclasses, so a `when` over them needs an `else`.
 */
public abstract class RpcException internal constructor(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause) {
    /**
     * HTTP or JSON-RPC 429. Wait [retryAfter], when known, before asking again. It is never negative and never longer
     * than [MAX_RETRY_AFTER], whatever the node or the transport said.
     */
    public class RateLimited(
        retryAfter: Duration?,
    ) : RpcException("Rate limited by the RPC node") {
        public val retryAfter: Duration? = retryAfter?.takeUnless { it.isNegative }?.let { minOf(it, MAX_RETRY_AFTER) }

        public companion object {
            /** A longer pause would leave payments unchecked for as long as a node cares to say. */
            public val MAX_RETRY_AFTER: Duration = Duration.ofMinutes(2)
        }
    }

    /**
     * The node was not reached or answered with an HTTP error status. [status] is that status, and null when no
     * answer arrived at all, as after a timeout.
     */
    public class Unreachable(
        message: String,
        cause: Throwable? = null,
        public val status: Int? = null,
    ) : RpcException(message, cause)

    /**
     * A JSON-RPC error answer. [transactionError] is the structured reason a node gives when it refuses a
     * transaction (`data.err`, on `sendTransaction` preflight): tell cases apart by it, not by the English message.
     * A name such as `InsufficientFundsForFee`, or compact JSON such as `{"InstructionError":[0,{"Custom":1}]}`,
     * and null for other errors.
     *
     * For the fee payer of a refund: `AccountNotFound` or `InvalidAccountForFee` mean it has no SOL (the second is
     * what public devnet answered), `InsufficientFundsForFee` less than the fee, and
     * `{"InsufficientFundsForRent":{"account_index":0}}` that something above zero but below the rent minimum would
     * be left.
     *
     * `{"InstructionError":[n,{"Custom":1}]}` depends on `RefundTransaction.createsTokenAccount`. When true, n = 0
     * means not enough SOL to create the receiver's token account and n = 1 not enough tokens to refund. When
     * false, n = 0 means not enough tokens.
     */
    public class NodeError(
        public val code: Long,
        message: String,
        transactionError: String? = null,
    ) : RpcException("RPC error $code: ${message.take(MAX_TEXT)}") {
        /** Null also when the node's reason is too long to be one of the chain's. */
        public val transactionError: String? = transactionError?.takeIf { it.length <= MAX_TEXT }
    }

    /**
     * The history holds a transaction of a newer version than the library reads. Its order stays incomplete:
     * update the library.
     */
    public class UnsupportedTransactionVersion(
        message: String,
    ) : RpcException(message.take(MAX_TEXT))

    /** An answer that is not the expected shape, or lacks data the node should have. */
    public class Malformed(
        message: String,
    ) : RpcException(message)

    /** The node serves another cluster than the configured one. */
    public class WrongCluster(
        genesisHash: String,
    ) : RpcException("Unexpected genesis hash ${genesisHash.take(MAX_HASH)}") {
        /** As the node reported it, cut to 64 characters. */
        public val genesisHash: String = genesisHash.take(MAX_HASH)
    }
}

// A node chooses these texts, and they end up in logs.
private const val MAX_TEXT = 500
private const val MAX_HASH = 64
