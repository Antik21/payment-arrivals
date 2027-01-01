package io.github.antik21.arrivals.localnet

import io.github.antik21.arrivals.MemoryScanStore
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.reconcile.OrderResult
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.reconcile.ReconciliationResult
import io.github.antik21.arrivals.request.TransferRequest
import io.github.antik21.arrivals.request.toTransferRequest
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.scan.ScanReport
import io.github.antik21.arrivals.scan.Scanner
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals

internal class Scan(
    val report: ScanReport,
    val result: ReconciliationResult,
) {
    operator fun get(order: PaymentOrder): OrderResult = result.orders.getValue(order.id)

    fun transfer(signature: String): ObservedTransfer = report.transfers.single { it.signature.base58 == signature }
}

/** One merchant with its own store; every test gets a fresh one, so histories do not mix. */
internal class Shop(
    val network: LocalNetwork,
    private val pageSize: Int = 2,
) {
    val merchant = network.wallet()
    val store = MemoryScanStore()
    val orders = mutableListOf<PaymentOrder>()

    suspend fun open(): Shop {
        network.fund(merchant.address, network.usdc, 0)
        return this
    }

    fun order(
        id: String,
        amount: String,
        createdAt: Instant = Instant.now(),
        validFor: Duration = Duration.ofHours(1),
    ): PaymentOrder =
        OrderFactory(Clock.fixed(createdAt, ZoneOffset.UTC))
            .create(
                id,
                merchant.address,
                network.usdc,
                amount,
                validFor,
                label = "Test shop, № 1 + 2",
                memo = "order $id",
            ).also(orders::add)

    /** What a wallet derives from the request URI alone, with the payer's choice of amount and fee. */
    suspend fun walletInstructions(
        order: PaymentOrder,
        payer: Keypair,
        amount: String? = null,
    ): List<Instruction> {
        val request = TransferRequest.parse(order.toTransferRequest().toUri())
        val mint = requireNotNull(request.splToken)
        val token = network.node.client().loadToken(mint, "?")
        val units = TokenAmount.parse(amount ?: requireNotNull(request.amount), token.decimals)
        val transfer =
            Ix.transfer(
                payer.address,
                request.recipient,
                mint,
                units.baseUnits.toLong(),
                token.decimals,
                request.references,
            )
        val create = Ix.createTokenAccount(payer.address, request.recipient, mint)
        return Ix.computeBudget() + listOfNotNull(create, request.memo?.let(Ix::memo), transfer)
    }

    suspend fun pay(
        order: PaymentOrder,
        payer: Keypair,
        amount: String? = null,
    ): String = network.send(walletInstructions(order, payer, amount), payer)

    /** A new scanner every time, and a complete scan is required. */
    suspend fun scan(rpc: RpcClient = network.node.client()): Scan {
        val report = Scanner(rpc, store, pageSize).scan(orders)
        assertEquals(emptyList(), report.failures.map { it.message })
        assertEquals(orders.map { it.id }.toSet(), report.completeOrderIds)
        val result = Reconciler.reconcile(orders, report, Instant.now())
        return Scan(report, result)
    }

    /** Scans after every listed signature became final. */
    suspend fun scanFinalized(vararg signatures: String): Scan {
        signatures.forEach { network.awaitStatus(it, "finalized") }
        return scan()
    }
}
