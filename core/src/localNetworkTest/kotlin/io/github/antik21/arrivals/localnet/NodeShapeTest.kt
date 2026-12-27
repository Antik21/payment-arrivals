package io.github.antik21.arrivals.localnet

import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.reference
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.ClassRule
import kotlin.test.Test
import kotlin.test.assertEquals

// Never seen by any node.
private const val UNKNOWN =
    "5VERv8NMvzbJMEkV8xnrLkEaWRtSz9CosKDYjCJjBRnbJLgp8uirBgmQpjKhoR4tjF3ZpRzrFmBV6UjKdiSZkQUW"
private const val AHEAD = 1_000_000_000L

/**
 * Pins where the real node and `FakeNode` agree and differ. The differences asserted here are Surfpool's own:
 * devnet answers as `FakeNode` does, so a failure after a Surfpool update means this list needs another look.
 */
class NodeShapeTest {
    @Test
    fun `every field FakeNode answers with is there, of the same type`(): Unit =
        runBlocking {
            val (signature, reference) = paid()
            val fake = FakeNode().apply { add(payment("known", 1, listOf(reference(1)))) }

            val listed = fake.answer("getSignaturesForAddress") { address(MERCHANT_ATA.base58) }
            val real = network.node.raw("getSignaturesForAddress") { address(reference) }
            // Surfpool sends no `transactionIndex`; devnet does.
            assertEquals(listOf("result[].transactionIndex: missing"), differences(listed, real))

            val transaction = fake.answer("getTransaction") { add("known") }
            val parsed = buildJsonObject { put("encoding", "jsonParsed") }
            val realTransaction =
                network.node.raw("getTransaction") {
                    add(signature)
                    add(parsed)
                }
            assertEquals(emptyList(), differences(transaction, realTransaction))
        }

    @Test
    fun `unknown signatures in a listing are not refused as devnet refuses them`(): Unit =
        runBlocking {
            val (signature, reference) = paid()

            fun list(option: String) =
                network.node.raw("getSignaturesForAddress") {
                    address(reference)
                    addJsonObject { put(option, UNKNOWN) }
                }

            // Devnet and FakeNode: error -32020 for both.
            assertEquals(emptyList(), signatures(list("before")))
            assertEquals(listOf(signature), signatures(list("until")))
        }

    @Test
    fun `minContextSlot is honoured by listings but not by getTransaction`(): Unit =
        runBlocking {
            val (signature, reference) = paid()
            val options = buildJsonObject { put("minContextSlot", AHEAD) }

            val listing =
                network.node.raw("getSignaturesForAddress") {
                    address(reference)
                    add(options)
                }
            assertEquals(-32016, code(listing))
            // Devnet and FakeNode: -32016 here too. The library then gets no transaction from a lagging node.
            val transaction =
                network.node.raw("getTransaction") {
                    add(signature)
                    add(options)
                }
            assertEquals(null, code(transaction))
        }

    @Test
    fun `an unknown transaction is null and an unknown status is null`(): Unit =
        runBlocking {
            assertEquals(JsonNull, network.node.raw("getTransaction") { add(UNKNOWN) }["result"])
            assertEquals(null, network.status(UNKNOWN))
        }

    private suspend fun paid(): Pair<String, String> {
        val shop = Shop(network).open()
        val payer = network.wallet()
        network.fund(payer.address, network.usdc, UNIT)
        val order = shop.order("shape", "1")
        val signature = shop.pay(order, payer)
        network.awaitStatus(signature, "finalized")
        return signature to order.reference.base58
    }

    private suspend fun FakeNode.answer(
        method: String,
        params: kotlinx.serialization.json.JsonArrayBuilder.() -> Unit,
    ): JsonObject {
        val request =
            buildJsonObject {
                put("method", method)
                put(
                    "params",
                    buildJsonArray {
                        params()
                        addJsonObject { put("limit", 10) }
                    },
                )
            }
        return Json.parseToJsonElement(post(request.toString()).body).jsonObject
    }

    private fun kotlinx.serialization.json.JsonArrayBuilder.address(value: String) {
        add(value)
    }

    private fun code(answer: JsonObject): Int? =
        answer["error"]
            ?.jsonObject
            ?.getValue("code")
            ?.jsonPrimitive
            ?.int

    private fun signatures(answer: JsonObject): List<String> =
        answer.getValue("result").jsonArray.map {
            it.jsonObject
                .getValue("signature")
                .jsonPrimitive.content
        }

    /** Paths present in [expected] that [actual] lacks or types differently; null fits any type. */
    private fun differences(
        expected: JsonElement,
        actual: JsonElement,
        path: String = "",
    ): List<String> =
        when {
            expected is JsonObject && actual is JsonObject -> {
                expected.flatMap { (name, value) ->
                    val at = if (path.isEmpty()) name else "$path.$name"
                    actual[name]?.let { differences(value, it, at) } ?: listOf("$at: missing")
                }
            }

            expected is JsonArray && actual is JsonArray -> {
                if (expected.isEmpty() || actual.isEmpty()) {
                    emptyList()
                } else {
                    differences(expected.first(), actual.first(), "$path[]")
                }
            }

            kind(expected) == kind(actual) || expected is JsonNull || actual is JsonNull -> {
                emptyList()
            }

            else -> {
                listOf("$path: ${kind(actual)} instead of ${kind(expected)}")
            }
        }

    private fun kind(element: JsonElement): String =
        when {
            element is JsonObject -> "object"
            element is JsonArray -> "array"
            element is JsonNull -> "null"
            element is JsonPrimitive && element.isString -> "string"
            element is JsonPrimitive && element.booleanOrNull != null -> "boolean"
            else -> "number"
        }

    private companion object {
        @ClassRule
        @JvmField
        val network = LocalNetwork()
    }
}
