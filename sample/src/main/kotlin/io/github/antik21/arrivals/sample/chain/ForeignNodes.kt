package io.github.antik21.arrivals.sample.chain

import io.github.antik21.arrivals.rpc.RpcException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The nodes of [urls] that turned out to serve another network, [checks] being what `RpcClient.checkNodes` said of
 * them. Named by host and port alone: the rest of a URL may hold a key.
 */
fun foreignNodes(
    urls: List<String>,
    checks: List<RpcException?>,
): List<String> =
    urls.zip(checks).filter { it.second is RpcException.WrongCluster }.map { (url, _) -> hostAndPort(url) }

// The library's own parser: whatever it takes for a node has a host here too.
private fun hostAndPort(url: String): String {
    val node = url.toHttpUrlOrNull() ?: return "?"
    val host = if (':' in node.host) "[${node.host}]" else node.host
    return if (node.port == HttpUrl.defaultPort(node.scheme)) host else "$host:${node.port}"
}
