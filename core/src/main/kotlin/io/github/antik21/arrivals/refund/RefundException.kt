package io.github.antik21.arrivals.refund

/** Why no refund transaction was built. [reason] says which rule refused it; the message is for logs. */
public sealed class RefundException(
    public val reason: Reason,
    message: String,
) : Exception(message) {
    /** No safe destination can be derived from the chain, or the given one is unsafe: ask the payer for a wallet. */
    public class AddressRequired(
        reason: Reason,
        message: String,
    ) : RefundException(reason, message)

    /** This transfer or amount must not be refunded by the builder. */
    public class NotRefundable(
        reason: Reason,
        message: String,
    ) : RefundException(reason, message)

    /** Later releases may add reasons, and say so in the changelog (ADR 0029). */
    public enum class Reason {
        /** The chain does not say who paid, and no address was given. */
        PayerUnknown,

        /** The address is the wallet that would send the refund. */
        SenderItself,

        /** The address is the mint of the order's token. */
        TokenMint,

        /** The address is the order's reference, for which nobody holds a key. */
        OrderReference,

        /** A known program, sysvar or the incinerator. */
        KnownProgram,

        /** Off the curve: a program address or a token account, for which nobody holds a key. */
        OffCurve,

        /** A token account or a mint, where the wallet itself is needed. */
        TokenAccount,

        /** An account owned by a program other than System, or a program itself. */
        ProgramAccount,

        /** A System account with data, so not an ordinary wallet. */
        AccountWithData,

        /** The transfer went to another wallet than the order's. */
        OtherRecipient,

        /** Not the order's token in its associated account: refund it by hand. */
        OtherAsset,

        /** The transfer can still vanish with a fork. */
        NotFinalized,

        /** The amount is above what is left of the transfer. */
        MoreThanLeft,
    }
}
