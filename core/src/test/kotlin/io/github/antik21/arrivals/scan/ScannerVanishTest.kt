package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.rateLimited
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import io.github.antik21.arrivals.rpc.RpcTransport
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val FINALIZED = OrderStatus.Paid(Confirmation.Finalized)

class ScannerVanishTest {
    private val fixture = ScanFixture()
    private val node = fixture.node
    private val store = fixture.store
    private val order = fixture.order

    /** A confirmed payment, then finalized, with a newer signature that the cursor will move to. */
    private suspend fun passedByCursor() {
        node.add(payment("real", 10_000_000, slot = 10), final = false)
        fixture.scan()
        node.finalize("real")
        node.add(FakeTransaction("dust", extraKeys = listOf(order.reference, MERCHANT_ATA), slot = 20))
    }

    /** A node whose ledger lacks [missing]; [inStatuses] says whether its status search lacks it too. */
    private fun holed(
        missing: String,
        inStatuses: Boolean,
    ) = RpcTransport { body ->
        val response = node.post(body)
        val result = Json.parseToJsonElement(response.body).jsonObject["result"]
        when {
            "getSignaturesForAddress" in body && result is JsonArray -> {
                FakeNode.answer(
                    JsonArray(
                        result.filter {
                            it.jsonObject
                                .getValue("signature")
                                .jsonPrimitive.content != missing
                        },
                    ),
                )
            }

            inStatuses && "getSignatureStatuses" in body && result is JsonObject -> {
                val asked =
                    Json
                        .parseToJsonElement(body)
                        .jsonObject
                        .getValue("params")
                        .jsonArray[0]
                        .jsonArray
                val values =
                    result.getValue("value").jsonArray.mapIndexed { index, value ->
                        if (asked[index].jsonPrimitive.content == missing) JsonNull else value
                    }
                FakeNode.answer(JsonObject(result + ("value" to JsonArray(values))))
            }

            else -> {
                response
            }
        }
    }

    private suspend fun scanWith(transport: RpcTransport) =
        Scanner(RpcClient(Cluster.DEVNET, transport), store).scan(listOf(order))

    @Test
    fun `a listing with a hole does not remove a transfer the node still knows`() =
        runTest {
            passedByCursor()

            val report = scanWith(holed("real", inStatuses = false))

            assertEquals(emptyList(), report.disappeared)
            assertEquals(FINALIZED, fixture.status(fixture.scan()))
        }

    @Test
    fun `a transfer dropped on the word of a holed node comes back`() =
        runTest {
            passedByCursor()
            val hole = holed("real", inStatuses = true)
            scanWith(hole)
            scanWith(hole)

            val report = fixture.scan()

            assertEquals(FINALIZED, fixture.status(report))
        }

    @Test
    fun `a store that never replaces a row loses nothing`() =
        runTest {
            val ignoring =
                object : ScanStore by store {
                    override suspend fun write(changes: Map<String, String?>) {
                        val known =
                            store.entries.keys
                                .filter { it.startsWith("transfer:") }
                                .toSet()
                        store.write(changes.filter { it.key !in known || it.value == null })
                    }
                }
            val scanner = Scanner(node.client(), ignoring)
            node.add(payment("real", 10_000_000), final = false)
            scanner.scan(listOf(order))
            node.finalize("real")

            repeat(3) {
                val report = scanner.scan(listOf(order))

                assertEquals(FINALIZED, fixture.status(report), "scan $it")
                assertEquals(emptyList(), report.disappeared, "scan $it")
            }
        }

    @Test
    fun `a backend behind the cursor does not throw the progress away`() =
        runTest {
            repeat(5) { node.add(payment("p$it", 1, slot = 10L + it)) }
            fixture.scan()
            val read = node.count("getTransaction")
            var once = true
            node.lagging = { method, _ -> (method == "getSignaturesForAddress" && once).also { if (it) once = false } }

            fixture.scan()
            fixture.scan()

            assertEquals(read, node.count("getTransaction"))
            assertEquals("p4", store.cursor(order.reference))
        }

    /** Listings show nothing, so only the status of a signature can speak for it. */
    private suspend fun scanUnlisted() =
        scanWith { body ->
            if ("getSignaturesForAddress" in body) FakeNode.answer(JsonArray(emptyList())) else node.post(body)
        }

    /** A confirmed payment that a fork then dropped, already noticed. */
    private suspend fun dropped() {
        node.add(payment("real", 10_000_000), final = false)
        fixture.scan()
        node.drop("real")
        fixture.scan()
    }

    private suspend fun stored() = store.transfers().map { it.confirmation }.distinct()

    @Test
    fun `a status from a node behind the finalized slot drops nothing`() =
        runTest {
            node.add(payment("real", 10_000_000), final = false)
            fixture.scan()
            node.lagging = { method, _ -> method == "getSignatureStatuses" }

            val report = scanUnlisted()

            assertEquals(emptyList(), report.disappeared)
            assertEquals(listOf(Confirmation.Confirmed), stored())
        }

    @Test
    fun `a status that cannot be read drops nothing`() =
        runTest {
            node.add(payment("real", 10_000_000), final = false)
            fixture.scan()
            node.drop("real")

            for (failing in listOf("getEpochInfo", "getSignatureStatuses")) {
                node.intercept = { method, _ -> RpcHttpResponse(503, "").takeIf { method == failing } }

                assertEquals(emptyList(), fixture.scan().disappeared, failing)
            }
        }

    @Test
    fun `a pending signature is left to its histories`() =
        runTest {
            node.add(payment("real", 10_000_000), final = false)
            fixture.scan()
            val read = node.count("getTransaction")

            scanUnlisted()

            assertEquals(read, node.count("getTransaction"))
            assertEquals(listOf(Confirmation.Confirmed), stored())
        }

    @Test
    fun `a dropped transfer is kept, reported until acknowledged and not counted`() =
        runTest {
            node.add(payment("real", 10_000_000), final = false)
            fixture.scan()
            node.drop("real")

            val first = fixture.scan()
            val second = fixture.scan()

            assertEquals(listOf("real"), first.disappeared.map { it.signature.name }.distinct())
            assertEquals(first.disappeared, second.disappeared)
            assertEquals(emptyList(), second.transfers)
            assertEquals(listOf(Confirmation.Dropped), stored())
        }

    @Test
    fun `a dropped transfer is left out even when the cluster cannot be checked`() =
        runTest {
            dropped()
            node.intercept = { method, _ -> RpcHttpResponse(503, "").takeIf { method == "getGenesisHash" } }

            assertEquals(emptyList(), fixture.scan().transfers)
        }

    @Test
    fun `a dropped transfer that lands again returns while pending`() =
        runTest {
            dropped()
            node.add(payment("real", 10_000_000, slot = 130), final = false)

            val report = scanUnlisted()

            assertEquals(listOf(Confirmation.Confirmed), report.transfers.map { it.confirmation }.distinct())
        }

    @Test
    fun `a dropped transfer is read again with the amount it finally delivered`() =
        runTest {
            dropped()
            node.add(payment("real", 4_000_000, slot = 130))

            val report = scanUnlisted()

            val transfer = report.transfers.single()
            assertEquals(Confirmation.Finalized, transfer.confirmation)
            assertEquals(4_000_000uL, transfer.amount.baseUnits)
            assertEquals(130, transfer.slot)
        }

    @Test
    fun `a transaction that finally failed is deleted`() =
        runTest {
            dropped()
            node.add(payment("real", 10_000_000, failed = true))

            val report = scanUnlisted()

            assertEquals(listOf("real"), report.disappeared.map { it.signature.name })
            assertEquals(emptyList(), store.transfers())
        }

    @Test
    fun `a confirmed transfer that finally failed is reported`() =
        runTest {
            node.add(payment("real", 10_000_000), final = false)
            fixture.scan()
            node.drop("real")
            node.add(payment("real", 10_000_000, failed = true))

            val report = scanUnlisted()

            assertEquals(listOf("real"), report.disappeared.map { it.signature.name }.distinct())
            assertEquals(emptyList(), store.transfers())
        }

    @Test
    fun `a finalized signature whose transaction cannot be read stays as it was`() =
        runTest {
            node.add(payment("real", 10_000_000), final = false)
            fixture.scan()
            node.finalize("real")
            node.intercept = { method, _ -> RpcHttpResponse(503, "").takeIf { method == "getTransaction" } }

            scanUnlisted()

            assertEquals(listOf(Confirmation.Confirmed), stored())
        }

    @Test
    fun `asks about more signatures than one request takes`() =
        runTest {
            repeat(300) { node.add(payment("p$it", 1, slot = 100L + it), final = false) }
            fixture.scan()
            repeat(300) { node.finalize("p$it") }

            scanUnlisted()

            assertEquals(listOf(Confirmation.Finalized), stored())
            // Besides these, a resumed read asks for the one signature it went on from.
            val batches =
                node.requests.count {
                    val asked = (it["params"] as JsonArray).firstOrNull() as? JsonArray
                    it.toString().contains("getSignatureStatuses") && asked != null && asked.size > 1
                }
            assertEquals(2, batches)
        }

    /** 300 finalized transfers, more than one status request takes, still stored as confirmed. */
    private suspend fun manyFinalizedSinceStored() {
        repeat(300) { node.add(payment("p$it", 1, slot = 100L + it), final = false) }
        fixture.scan()
        repeat(300) { node.finalize("p$it") }
    }

    private suspend fun finalizedRows() = store.transfers().count { it.confirmation == Confirmation.Finalized }

    @Test
    fun `progress over many transfers survives a rate limit`() =
        runTest {
            manyFinalizedSinceStored()

            repeat(4) {
                var reads = 100
                node.intercept = { method, _ ->
                    rateLimited(1).takeIf { method == "getTransaction" && reads-- <= 0 }
                }
                fixture.scan()
            }

            assertEquals(300, finalizedRows())
        }

    @Test
    fun `a cancelled check keeps what it had already read`() =
        runTest {
            manyFinalizedSinceStored()
            var reads = 100
            val cancelled =
                RpcTransport { body ->
                    if ("\"getTransaction\"" in body && reads-- <= 0) throw CancellationException("cancelled")
                    node.post(body)
                }

            assertFailsWith<CancellationException> { scanWith(cancelled) }

            assertEquals(100, finalizedRows())
        }
}
