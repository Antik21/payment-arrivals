package io.github.antik21.arrivals.refund

import com.solana.programs.MemoProgram
import com.solana.programs.TokenProgram
import com.solana.transaction.AccountMeta
import com.solana.transaction.Message
import com.solana.transaction.Transaction
import com.solana.transaction.TransactionInstruction
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Programs
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.deriveTokenAddress
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.refund.RefundException.Reason
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.accountInfo
import kotlinx.coroutines.withContext

/**
 * [transaction] is a serialized legacy transaction with an empty signature, to be signed and sent by the wallet of
 * the order's recipient, which pays the fee. The chain accepts it up to block height [lastValidBlockHeight].
 *
 * Two refunds of one transfer can both land. Have the wallet sign without sending, store
 * [transactionSignature][io.github.antik21.arrivals.rpc.transactionSignature] of the signed bytes together with
 * [lastValidBlockHeight], then send with [RpcClient.sendTransaction], again with the same bytes if in doubt. Build
 * another refund of the same transfer only after [RpcClient.transactionOutcome] said
 * [Failed][io.github.antik21.arrivals.rpc.TransactionOutcome.Failed] or
 * [DidNotLand][io.github.antik21.arrivals.rpc.TransactionOutcome.DidNotLand].
 */
public class RefundTransaction(
    transaction: ByteArray,
    public val destinationOwner: Address,
    public val amount: TokenAmount,
    public val createsTokenAccount: Boolean,
    public val lastValidBlockHeight: Long,
) {
    private val bytes = transaction.copyOf()

    /** A copy: changing it changes nothing here. */
    public val transaction: ByteArray get() = bytes.copyOf()

    override fun equals(other: Any?): Boolean =
        other is RefundTransaction &&
            bytes.contentEquals(other.bytes) &&
            destinationOwner == other.destinationOwner &&
            amount == other.amount &&
            createsTokenAccount == other.createsTokenAccount &&
            lastValidBlockHeight == other.lastValidBlockHeight

    override fun hashCode(): Int =
        listOf(bytes.contentHashCode(), destinationOwner, amount, createsTokenAccount, lastValidBlockHeight).hashCode()

    override fun toString(): String =
        "RefundTransaction(destinationOwner=$destinationOwner, amount=${amount.toDecimalString()}, " +
            "createsTokenAccount=$createsTokenAccount, lastValidBlockHeight=$lastValidBlockHeight, " +
            "transaction=${bytes.size} bytes)"
}

/** Everything refunded from one transfer before; zero before its first refund. The caller records it. */
public class AlreadyRefunded(
    public val total: TokenAmount,
) {
    override fun equals(other: Any?): Boolean = other is AlreadyRefunded && total == other.total

    override fun hashCode(): Int = total.hashCode()

    override fun toString(): String = "AlreadyRefunded(total=$total)"
}

/** Builds refunds; holds no keys and sends nothing itself. */
public class RefundBuilder(
    private val rpc: RpcClient,
) {
    /**
     * Returns [amount] of [transfer] to [ObservedTransfer.payer], if the transfer carries the order's reference.
     * Otherwise, and for a payment with a sponsored fee, [destinationOwner] is required: ask the payer.
     *
     * [alreadyRefunded] is a type of its own, so that the two amounts cannot change places.
     *
     * A destination must not exist yet or be a plain System account: mints, token accounts, programs and the
     * order's reference are refused, because what is sent there is lost. The memo, public on chain, is
     * [refundMemo]; keep personal data out of order ids.
     * [destinationOwner] overrides the payer. A transfer that is only Confirmed is refused: it can still vanish with
     * a fork, and the refund would then pay out money that never arrived. It works on the dispatcher of the client.
     *
     * @throws IllegalArgumentException for a zero [amount], or amounts whose decimals are not the token's.
     * @throws RefundException when the transfer, amount or destination is refused.
     * @throws io.github.antik21.arrivals.rpc.RpcException when the node cannot be relied on.
     */
    public suspend fun build(
        order: PaymentOrder,
        transfer: ObservedTransfer,
        amount: TokenAmount,
        alreadyRefunded: AlreadyRefunded,
        destinationOwner: Address? = null,
    ): RefundTransaction =
        withContext(rpc.dispatcher) { assemble(order, transfer, amount, alreadyRefunded.total, destinationOwner) }

    private suspend fun assemble(
        order: PaymentOrder,
        transfer: ObservedTransfer,
        amount: TokenAmount,
        alreadyRefunded: TokenAmount,
        destinationOwner: Address?,
    ): RefundTransaction {
        checkAmount(order, transfer, amount, alreadyRefunded)
        val destination = refundDestination(order, transfer, destinationOwner)
        val rpc = this.rpc.operation()
        rpc.verifyCluster()
        rpc.requireWallet(destination)
        val mint = order.token.mint
        val source = deriveTokenAddress(order.recipient, mint)
        val target = deriveTokenAddress(destination, mint)
        val create = rpc.accountInfo(target) == null
        val payer = order.recipient.toPublicKey()
        val message = Message.Builder()
        if (create) message.addInstruction(createTokenAccount(order.recipient, target, destination, mint))
        message.addInstruction(
            TokenProgram.transferChecked(
                source.toPublicKey(),
                target.toPublicKey(),
                amount.baseUnits.toLong(),
                order.token.decimals.toByte(),
                payer,
                mint.toPublicKey(),
            ),
        )
        message.addInstruction(MemoProgram.publishMemo(payer, refundMemo(order, transfer.signature)))
        val latest = rpc.latestBlockhash()
        val built = message.setRecentBlockhash(latest.blockhash).build()
        return RefundTransaction(
            transaction = Transaction(built).serialize(),
            destinationOwner = destination,
            amount = amount,
            createsTokenAccount = create,
            lastValidBlockHeight = latest.lastValidBlockHeight,
        )
    }

    private fun checkAmount(
        order: PaymentOrder,
        transfer: ObservedTransfer,
        amount: TokenAmount,
        alreadyRefunded: TokenAmount,
    ) {
        require(amount.baseUnits > 0u) { "Nothing to refund" }
        val decimals = order.token.decimals
        require(amount.decimals == decimals && alreadyRefunded.decimals == decimals) {
            "Decimals differ from $decimals"
        }
        when {
            transfer.recipient != order.recipient -> {
                refuse(Reason.OtherRecipient, "Transfer went to another wallet")
            }

            transfer.asset != Asset.SplToken(order.token.mint, associated = true) ||
                transfer.amount.decimals != decimals -> {
                refuse(Reason.OtherAsset, "Refund this asset by hand")
            }

            transfer.confirmation != Confirmation.Finalized -> {
                refuse(Reason.NotFinalized, "Transfer is not finalized yet")
            }

            alreadyRefunded.baseUnits > transfer.amount.baseUnits ||
                amount.baseUnits > transfer.amount.baseUnits - alreadyRefunded.baseUnits -> {
                refuse(Reason.MoreThanLeft, "More than this transfer has left to refund")
            }
        }
    }

    private fun refuse(
        reason: Reason,
        message: String,
    ): Nothing = throw RefundException.NotRefundable(reason, message)

    // Built by hand: web3-solana only offers the non-idempotent variant, which fails if the account exists.
    private fun createTokenAccount(
        payer: Address,
        account: Address,
        owner: Address,
        mint: Address,
    ): TransactionInstruction =
        TransactionInstruction(
            Programs.ASSOCIATED_TOKEN.toPublicKey(),
            listOf(
                AccountMeta(payer.toPublicKey(), true, true),
                AccountMeta(account.toPublicKey(), false, true),
                AccountMeta(owner.toPublicKey(), false, false),
                AccountMeta(mint.toPublicKey(), false, false),
                AccountMeta(Programs.SYSTEM.toPublicKey(), false, false),
                AccountMeta(Programs.TOKEN.toPublicKey(), false, false),
            ),
            byteArrayOf(1),
        )
}
