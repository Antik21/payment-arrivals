package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.Token

/**
 * Which nodes and which test USDC mint the app talks to. [fallbacks] are further nodes of the same cluster, asked
 * when the first fails.
 */
data class Endpoint(
    val cluster: Cluster,
    val token: Token,
    val fallbacks: List<String> = emptyList(),
) {
    companion object {
        // The one place to list further devnet nodes. No second public one without a key is known.
        val DEVNET = Endpoint(Cluster.DEVNET, Token.DEVNET_USDC, fallbacks = emptyList())
    }
}
