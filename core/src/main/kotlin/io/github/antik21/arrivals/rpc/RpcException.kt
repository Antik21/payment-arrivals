package io.github.antik21.arrivals.rpc

import java.io.IOException
import java.time.Duration

/** Why the node could not be relied on. None of these say anything about whether a payment exists. */
public sealed class RpcException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause) {
    /** HTTP or JSON-RPC 429. Wait [retryAfter], when known, before asking again. */
    public class RateLimited(
        public val retryAfter: Duration?,
    ) : RpcException("Rate limited by the RPC node")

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
        public val transactionError: String? = null,
    ) : RpcException("RPC error $code: $message")

    /**
     * The history holds a transaction of a newer version than the library reads. Its order stays incomplete:
     * update the library.
     */
    public class UnsupportedTransactionVersion(
        message: String,
    ) : RpcException(message)

    /** An answer that is not the expected shape, or lacks data the node should have. */
    public class Malformed(
        message: String,
    ) : RpcException(message)

    /** The node serves another cluster than the configured one. */
    public class WrongCluster(
        public val genesisHash: String,
    ) : RpcException("Unexpected genesis hash $genesisHash")
}
