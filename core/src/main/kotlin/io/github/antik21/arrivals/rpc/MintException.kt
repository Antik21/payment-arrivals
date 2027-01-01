package io.github.antik21.arrivals.rpc

/** The node answered, and what is at the address cannot be used as the token of an order. */
public class MintException(
    public val reason: Reason,
    message: String,
) : Exception(message) {
    /** Later releases may add reasons, and say so in the changelog (ADR 0029). */
    public enum class Reason {
        /** Nothing is at the address on this cluster. */
        NoAccount,

        /** A Token-2022 mint, which is not supported. */
        Token2022,

        /** The account belongs to another program. */
        NotTokenProgram,

        /** An account of the Token program that is not a mint, such as a token account. */
        NotAMint,
    }
}
