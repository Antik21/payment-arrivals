package io.github.antik21.arrivals.sample.chain

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.rpc.OkHttpRpcTransport
import io.github.antik21.arrivals.rpc.RpcClient
import okhttp3.OkHttpClient
import java.time.Duration

val CALL_TIMEOUT: Duration = Duration.ofSeconds(10)

fun nodeClient(
    cluster: Cluster,
    callTimeout: Duration = CALL_TIMEOUT,
    fallbacks: List<String> = emptyList(),
): RpcClient {
    // For the whole call, so that a node that accepts and never answers cannot hold a round for long.
    val http = OkHttpClient.Builder().callTimeout(callTimeout).build()
    return RpcClient(
        cluster,
        OkHttpRpcTransport(cluster.rpcUrl, http),
        fallbacks.map { OkHttpRpcTransport(it, http) },
    )
}
