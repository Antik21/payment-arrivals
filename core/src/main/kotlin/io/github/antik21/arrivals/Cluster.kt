package io.github.antik21.arrivals

/**
 * An RPC endpoint and the genesis hash it must report; scanning and refunds refuse any other cluster.
 *
 * [rpcUrl] must be https. Plain http is accepted only for this computer: `localhost`, a loopback address, or
 * `10.0.2.2` as an Android emulator calls its host.
 *
 * @throws IllegalArgumentException for a blank [name], a [rpcUrl] that cannot be asked, or a [genesisHash] that is
 * not 32 bytes in base58.
 */
public data class Cluster(
    val name: String,
    val rpcUrl: String,
    val genesisHash: String,
) {
    init {
        require(name.isNotBlank()) { "Cluster name is blank" }
        requireEndpoint(rpcUrl)
        // A genesis hash has the same form as an address.
        require(runCatching { Address(genesisHash) }.isSuccess) { "Not a genesis hash: $genesisHash" }
    }

    public companion object {
        /** The public devnet endpoint, heavily rate limited. */
        public val DEVNET: Cluster =
            Cluster("devnet", "https://api.devnet.solana.com", "EtWTRABZaYq6iMfeYKouRu166VU2xqa1wcaWoxPkrZBG")
    }
}
