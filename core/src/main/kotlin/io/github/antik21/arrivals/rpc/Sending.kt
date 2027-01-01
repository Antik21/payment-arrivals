package io.github.antik21.arrivals.rpc

import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put

private const val PREFLIGHT_FAILURE = -32002L
private const val ALREADY_PROCESSED = "already been processed"

internal suspend fun Node.send(
    encoded: String,
    signature: String,
): String {
    val result =
        try {
            call("sendTransaction") {
                add(encoded)
                addJsonObject {
                    put("encoding", "base64")
                    put("preflightCommitment", RpcClient.COMMITMENT)
                }
            }
        } catch (e: RpcException.NodeError) {
            val processed = e.code == PREFLIGHT_FAILURE && ALREADY_PROCESSED in e.message.orEmpty()
            if (processed) return signature
            throw e
        }
    if (result.asString("signature") != signature) malformed("another signature was returned")
    return signature
}
