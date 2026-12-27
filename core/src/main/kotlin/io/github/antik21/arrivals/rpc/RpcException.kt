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

    /** The node was not reached or answered with an HTTP error status. */
    public class Unreachable(
        message: String,
        cause: Throwable? = null,
    ) : RpcException(message, cause)

    /** A JSON-RPC error answer. */
    public class NodeError(
        public val code: Long,
        message: String,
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
