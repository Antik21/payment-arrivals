package io.github.antik21.arrivals

import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.refund.RefundBuilder
import io.github.antik21.arrivals.refund.RefundTransaction
import io.github.antik21.arrivals.request.toTransferRequest
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.SignatureStatus
import io.github.antik21.arrivals.scan.ScanStore
import io.github.antik21.arrivals.scan.Scanner
import java.time.Duration

/**
 * The whole flow. The application supplies [store], shows the URI and signs the refund with its wallet.
 * Run it from a background dispatcher.
 */
internal suspend fun receivePayment(
    rpc: RpcClient,
    store: ScanStore,
    merchantWallet: String,
    showRequest: (uri: String) -> Unit,
    awaitNextPoll: suspend () -> Unit,
): Pair<PaymentOrder, List<ObservedTransfer>> {
    val order =
        OrderFactory().create(
            id = "coffee-42",
            recipient = Address(merchantWallet),
            token = Token.DEVNET_USDC,
            amount = "4.50",
            validFor = Duration.ofMinutes(10),
            label = "Corner cafe",
        )
    // Persist the order before the payer can see it.
    showRequest(order.toTransferRequest().toUri())

    val scanner = Scanner(rpc, store)
    while (true) {
        val report = scanner.scan(listOf(order))
        val result =
            Reconciler.reconcile(
                orders = listOf(order),
                transfers = report.transfers,
                now = SystemTimeSource.now(),
                incompleteOrderIds = report.incompleteOrders,
            )
        val outcome = result.orders.getValue(order.id)
        // Confirmed is enough to hand over goods of small value; a refund needs Finalized.
        if (outcome.status == OrderStatus.Paid(Confirmation.Finalized)) return order to outcome.transfers
        // On Expired, Unknown or PartiallyPaid show the state and outcome.issues, and keep polling as needed.
        awaitNextPoll()
    }
}

internal suspend fun refundInFull(
    rpc: RpcClient,
    order: PaymentOrder,
    transfer: ObservedTransfer,
    refundedBefore: TokenAmount,
): RefundTransaction =
    // Throws RefundException.AddressRequired when the payer must be asked; pass destinationOwner then.
    RefundBuilder(rpc).build(
        order = order,
        transfer = transfer,
        amount = TokenAmount(transfer.amount.baseUnits - refundedBefore.baseUnits, transfer.amount.decimals),
        alreadyRefunded = refundedBefore,
    )

/** Ask this before building a second refund of a transfer; [signature] is what the wallet sent for [previous]. */
internal suspend fun refundMayBeRebuilt(
    rpc: RpcClient,
    previous: RefundTransaction,
    signature: String,
): Boolean {
    // The height first: an absence seen before the blockhash died proves nothing.
    val expired = rpc.blockHeight() > previous.lastValidBlockHeight
    return when (rpc.signatureStatus(signature)) {
        SignatureStatus.Failed -> true
        SignatureStatus.Unknown -> expired
        SignatureStatus.Pending, SignatureStatus.Finalized -> false
    }
}
