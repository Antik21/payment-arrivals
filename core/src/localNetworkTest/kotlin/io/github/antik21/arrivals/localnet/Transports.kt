package io.github.antik21.arrivals.localnet

import io.github.antik21.arrivals.rpc.RpcHttpResponse
import io.github.antik21.arrivals.rpc.RpcTransport

/**
 * The node's real listings, relabelled as not final yet. Surfpool finalizes a block as soon as it is made, so the
 * `confirmed` stage of a real cluster, seconds long there, cannot be observed on it.
 */
internal class NotFinalYet(
    private val node: RpcTransport,
) : RpcTransport {
    override suspend fun post(body: String): RpcHttpResponse {
        val answer = node.post(body)
        val relabelled =
            answer.body.replace(""""confirmationStatus":"finalized"""", """"confirmationStatus":"confirmed"""")
        return RpcHttpResponse(answer.status, relabelled, answer.retryAfterSeconds)
    }
}

/**
 * Surfpool names the slot it started at as its first block, though nothing precedes it: left so, the orders of these
 * tests, made seconds later, could not be told unpaid. `solana-test-validator` names slot 0.
 */
internal class FromItsStart(
    private val node: RpcTransport,
) : RpcTransport {
    override suspend fun post(body: String): RpcHttpResponse =
        if (""""method":"getFirstAvailableBlock"""" in body) {
            RpcHttpResponse(200, """{"jsonrpc":"2.0","id":1,"result":0}""")
        } else {
            node.post(body)
        }
}

/** Remembers which methods were asked for. */
internal class Counting(
    private val node: RpcTransport,
    private val bodies: MutableList<String>,
) : RpcTransport {
    override suspend fun post(body: String): RpcHttpResponse {
        bodies += body
        return node.post(body)
    }
}
