package io.github.antik21.arrivals

/**
 * A mint of the classic Token program. Token-2022 mints are not supported and their transfers never count.
 *
 * [decimals] must match the mint; `RpcClient.loadToken` reads it from chain and refuses other programs.
 * Throws [IllegalArgumentException] for [decimals] outside 0..255, the range of a mint.
 */
public data class Token(
    val mint: Address,
    val decimals: Int,
    val symbol: String,
) {
    init {
        require(decimals in 0..TokenAmount.MAX_DECIMALS) { "Decimals out of range: $decimals" }
    }

    public companion object {
        /** Circle's test USDC on devnet. */
        public val DEVNET_USDC: Token = Token(Address("4zMMC9srt5Ri5X14GAgXhaHii3GnPAEERYPJgZJDncDU"), 6, "USDC")
    }
}
