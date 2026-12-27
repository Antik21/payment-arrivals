package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.Token

/** Which node and which test USDC mint the app talks to. */
data class Endpoint(
    val cluster: Cluster,
    val token: Token,
) {
    companion object {
        val DEVNET = Endpoint(Cluster.DEVNET, Token.DEVNET_USDC)
    }
}
