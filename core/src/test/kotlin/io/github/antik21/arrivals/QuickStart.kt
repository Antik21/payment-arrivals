package io.github.antik21.arrivals

import io.github.antik21.arrivals.reconcile.OrderResult
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.request.toTransferRequest
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.scan.ScanStore
import io.github.antik21.arrivals.scan.Scanner
import java.time.Duration
import java.time.Instant

internal fun newOrder(wallet: Address): PaymentOrder =
    OrderFactory().create(
        id = "coffee-42",
        recipient = wallet,
        token = Token.DEVNET_USDC,
        amount = "4.50",
        validFor = Duration.ofMinutes(10),
    )

/** Save the order first, then show this as a QR code or an NFC tag. */
internal fun paymentUri(order: PaymentOrder): String = order.toTransferRequest().toUri()

/** Keep one per store. */
internal fun newScanner(store: ScanStore): Scanner = Scanner(RpcClient(Cluster.DEVNET), store)

/** Call it again after a pause, until the order is paid and finalized. */
internal suspend fun check(
    scanner: Scanner,
    openOrders: List<PaymentOrder>,
): Map<String, OrderResult> {
    val report = scanner.scan(openOrders)
    return Reconciler.reconcile(openOrders, report, Instant.now()).orders
}
