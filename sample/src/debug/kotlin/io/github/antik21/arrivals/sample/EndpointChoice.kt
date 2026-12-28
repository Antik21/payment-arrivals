package io.github.antik21.arrivals.sample

import android.content.Intent
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.Token

// The emulator's name for the computer, and the device's own loopback for `adb reverse`.
private val LOCAL = Regex("http://(10\\.0\\.2\\.2|127\\.0\\.0\\.1|localhost)(:[0-9]{1,5})?/?")

/**
 * Debug builds only: a node on this computer, given by the extras `rpcUrl`, `genesisHash` and `mint`, with further
 * ones in `fallbackUrls`, comma separated.
 * Other hosts are refused, so no build can be pointed at a public network this way.
 */
internal fun endpointFrom(intent: Intent): Endpoint {
    val url = intent.getStringExtra("rpcUrl")?.takeIf(LOCAL::matches) ?: return Endpoint.DEVNET
    val genesis = intent.getStringExtra("genesisHash") ?: return Endpoint.DEVNET
    val mint = runCatching { Address(intent.getStringExtra("mint").orEmpty()) }.getOrNull() ?: return Endpoint.DEVNET
    val fallbacks =
        intent
            .getStringExtra("fallbackUrls")
            .orEmpty()
            .split(',')
            .filter(LOCAL::matches)
    return Endpoint(Cluster("local", url, genesis), Token(mint, 6, "USDC"), fallbacks)
}
