package io.github.antik21.arrivals

/**
 * A mint of the classic Token program. Token-2022 mints are not supported and their transfers never count.
 *
 * [decimals] must match the mint; `RpcClient.loadToken` reads it from chain and refuses other programs.
 */
public data class Token(
    val mint: Address,
    val decimals: Int,
    val symbol: String,
) {
    public companion object {
        /** Circle's test USDC on devnet. */
        public val DEVNET_USDC: Token = Token(Address("4zMMC9srt5Ri5X14GAgXhaHii3GnPAEERYPJgZJDncDU"), 6, "USDC")
    }
}
