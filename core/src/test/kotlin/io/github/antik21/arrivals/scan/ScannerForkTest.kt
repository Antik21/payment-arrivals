package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.MemoryScanStore
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScannerForkTest {
    @Test
    fun `a node that changes fork between the pages of a first read does not complete the order`() =
        runTest {
            val order = order()
            val node = FakeNode().apply { forgetsQuietly = true }
            node.add(payment("full", 10_000_000, listOf(order.reference), slot = 10))
            node.add(FakeTransaction("dust", extraKeys = listOf(order.reference), slot = 50), final = false)
            node.finalizedSlot = 40
            node.intercept = { method, first ->
                val options = (node.requests.last()["params"] as JsonArray).getOrNull(1) as? JsonObject
                val history = method == "getSignaturesForAddress"
                if (history && options?.get("before") != null) node.drop("dust")
                RpcHttpResponse(503, "").takeIf { history && first == MERCHANT_ATA.base58 }
            }
            val store = MemoryScanStore()
            val scanner = Scanner(node.client(), store, 1)

            val report = scanner.scan(listOf(order))
            val status =
                Reconciler
                    .reconcile(listOf(order), report, START.plusSeconds(10_000))
                    .orders
                    .getValue(order.id)
                    .status

            assertTrue(status != OrderStatus.Expired, "a paid order is shown $status")
            assertTrue(store.readUpTo(order.reference) < 10, "read past a payment that was not listed")
            assertEquals(listOf("full"), scanner.scan(listOf(order)).transfers.map { it.signature.name })
        }

    // The entry a later scan resumes from may be unknown to another backend behind the same address.
    @Test
    fun `an end reported below an entry of an earlier scan is confirmed with one node too`() =
        runTest {
            val order = order()
            val node = FakeNode().apply { forgetsQuietly = true }
            node.add(payment("full", 10_000_000, listOf(order.reference), slot = 10))
            node.add(FakeTransaction("dust", extraKeys = listOf(order.reference), slot = 30))
            node.intercept = { method, first ->
                val options = (node.requests.last()["params"] as JsonArray).getOrNull(1) as? JsonObject
                val below = method == "getSignaturesForAddress" && options?.get("before") != null
                RpcHttpResponse(503, "").takeIf { below || first == MERCHANT_ATA.base58 }
            }
            val scanner = Scanner(node.client(), MemoryScanStore(), 1)
            scanner.scan(listOf(order))

            node.intercept = { _, first -> RpcHttpResponse(503, "").takeIf { first == MERCHANT_ATA.base58 } }
            node.drop("dust")
            val report = scanner.scan(listOf(order))

            assertTrue(order.id !in report.completeOrderIds, "complete without the payment below")
        }
}
