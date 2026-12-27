package io.github.antik21.arrivals

/** An RPC endpoint and the genesis hash it must report; scanning and refunds refuse any other cluster. */
public data class Cluster(
    val name: String,
    val rpcUrl: String,
    val genesisHash: String,
) {
    public companion object {
        /** The public devnet endpoint, heavily rate limited. */
        public val DEVNET: Cluster =
            Cluster("devnet", "https://api.devnet.solana.com", "EtWTRABZaYq6iMfeYKouRu166VU2xqa1wcaWoxPkrZBG")
    }
}
