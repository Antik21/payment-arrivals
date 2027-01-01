package consumer

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.associatedTokenAddress
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.refund.AlreadyRefunded
import io.github.antik21.arrivals.refund.RefundBuilder
import io.github.antik21.arrivals.request.toTransferRequest
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcTransport
import io.github.antik21.arrivals.scan.ScanStore
import io.github.antik21.arrivals.scan.Scanner
import java.time.Duration
import java.time.Instant

// Addresses of real devnet wallets: a refund goes to a point on the curve only.
private val MERCHANT = Address("FLUKaShMGJz2E3yy2kqqvQL3Sk1dWEVGRCa8fVRy93QX")
private val PAYER = Address("Cf9abfrZbkkcKthpkKqwmA8H3LiGtGZ2ZL8NsfQzYLQP")

class MemoryStore : ScanStore {
    private val entries = mutableMapOf<String, String>()

    override suspend fun read(): Map<String, String> = entries.toMap()

    override suspend fun write(changes: Map<String, String?>) {
        changes.forEach { (key, value) -> if (value == null) entries -= key else entries[key] = value }
    }
}

/** The node of the scenario. A server builds the same one from [FakeNode.query]. */
suspend fun fakeNode(
    reference: Address,
    units: Long,
    blockTime: Long,
): FakeNode {
    val mint = Token.DEVNET_USDC.mint
    return FakeNode(
        reference = reference,
        payer = PAYER,
        payerAccount = associatedTokenAddress(PAYER, mint),
        merchant = MERCHANT,
        merchantAccount = associatedTokenAddress(MERCHANT, mint),
        mint = mint,
        units = units,
        blockTime = blockTime,
    )
}

/** The main path of docs/usage.md: request, scan, reconcile, close, refund. Throws when a step gives another result. */
suspend fun runScenario(connect: (FakeNode) -> RpcTransport = { it }): String {
    val order =
        OrderFactory().create(
            id = "coffee-42",
            recipient = MERCHANT,
            token = Token.DEVNET_USDC,
            amount = "4.50",
            validFor = Duration.ofMinutes(10),
            label = "Corner cafe",
        )
    val uri = order.toTransferRequest().toUri()
    check(uri.startsWith("solana:$MERCHANT?amount=4.5")) { uri }

    val node = fakeNode(order.reference, order.amount.baseUnits.toLong(), order.createdAt.epochSecond + 30)
    val rpc = RpcClient(Cluster.DEVNET, connect(node))
    val scanner = Scanner(rpc, MemoryStore())

    val report = scanner.scan(listOf(order))
    check(report.failures.isEmpty()) { "Scan failed: ${report.failures}" }
    val result = Reconciler.reconcile(listOf(order), report, Instant.now())
    val outcome = result.orders.getValue(order.id)
    check(outcome.status == OrderStatus.Paid(Confirmation.Finalized)) { "Status ${outcome.status}" }
    check(outcome.issues.isEmpty()) { "Issues ${outcome.issues}" }

    val closed = scanner.close(listOf(order), result).closed
    check(order in closed) { "Not closed" }

    val transfer = outcome.transfers.single()
    val refund =
        RefundBuilder(rpc).build(
            order = order,
            transfer = transfer,
            amount = transfer.amount,
            alreadyRefunded = AlreadyRefunded(TokenAmount(0u, order.token.decimals)),
        )
    check(refund.destinationOwner == PAYER && refund.createsTokenAccount) { "$refund" }
    check(refund.transaction.isNotEmpty())
    return "paid ${transfer.amount.toDecimalString()}, closed, refund of ${refund.transaction.size} bytes"
}
