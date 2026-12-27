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
import io.github.antik21.arrivals.associatedTokenAddress
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.rpc.RpcClient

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
    public val transaction: ByteArray,
    public val destinationOwner: Address,
    public val amount: TokenAmount,
    public val createsTokenAccount: Boolean,
    public val lastValidBlockHeight: Long,
)

/** Builds refunds; holds no keys and sends nothing itself. */
public class RefundBuilder(
    private val rpc: RpcClient,
) {
    /**
     * Returns [amount] of [transfer] to [ObservedTransfer.payer], if the transfer carries the order's reference.
     * Otherwise, and for a payment with a sponsored fee, [destinationOwner] is required: ask the payer.
     *
     * [alreadyRefunded] is everything refunded from this transfer before; the caller records it, per signature.
     *
     * A destination must not exist yet or be a plain System account: mints, token accounts, programs and the
     * order's reference are refused, because what is sent there is lost. The memo, public on chain, is
     * `refund:<order id>:<transfer signature>` with a long id cut; keep personal data out of order ids.
     * Call it from a background dispatcher.
     * [destinationOwner] overrides the payer. A transfer that is only Confirmed is refused: it can still
     * vanish with a fork, and the refund would then pay out money that never arrived.
     *
     * @throws RefundException when the transfer, amount or destination is refused.
     * @throws io.github.antik21.arrivals.rpc.RpcException when the node cannot be relied on.
     */
    public suspend fun build(
        order: PaymentOrder,
        transfer: ObservedTransfer,
        amount: TokenAmount,
        alreadyRefunded: TokenAmount,
        destinationOwner: Address? = null,
    ): RefundTransaction {
        checkAmount(order, transfer, amount, alreadyRefunded)
        val destination = refundDestination(order, transfer, destinationOwner)
        rpc.verifyCluster()
        rpc.requireWallet(destination)
        val mint = order.token.mint
        val source = associatedTokenAddress(order.recipient, mint)
        val target = associatedTokenAddress(destination, mint)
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
        message.addInstruction(MemoProgram.publishMemo(payer, memo(order, transfer)))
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
        val decimals = order.token.decimals
        val refusal =
            when {
                transfer.recipient != order.recipient -> {
                    "Transfer went to another wallet"
                }

                transfer.asset != Asset.SplToken(order.token.mint, associated = true) -> {
                    "Refund this asset by hand"
                }

                transfer.confirmation != Confirmation.Finalized -> {
                    "Transfer is not finalized yet"
                }

                listOf(transfer.amount, amount, alreadyRefunded).any { it.decimals != decimals } -> {
                    "Decimals differ"
                }

                amount.baseUnits == 0uL -> {
                    "Nothing to refund"
                }

                alreadyRefunded.baseUnits > transfer.amount.baseUnits ||
                    amount.baseUnits > transfer.amount.baseUnits - alreadyRefunded.baseUnits -> {
                    "More than this transfer has left to refund"
                }

                else -> {
                    return
                }
            }
        throw RefundException.NotRefundable(refusal)
    }

    // The signature keeps equal refunds of two transfers apart; the cut keeps any order id within a packet.
    private fun memo(
        order: PaymentOrder,
        transfer: ObservedTransfer,
    ): String {
        val cut = order.id.take(MEMO_ID_CHARS)
        val id = if (cut.last().isHighSurrogate()) cut.dropLast(1) else cut
        return "refund:$id:${transfer.signature}"
    }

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

private const val MEMO_ID_CHARS = 64
