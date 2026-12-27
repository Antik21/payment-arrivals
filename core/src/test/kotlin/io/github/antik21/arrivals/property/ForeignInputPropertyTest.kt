package io.github.antik21.arrivals.property

import io.github.antik21.arrivals.MERCHANT
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.Listing
import io.github.antik21.arrivals.detect.detectTransfers
import io.github.antik21.arrivals.fixtureTransaction
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.request.TransferRequest
import io.github.antik21.arrivals.rpc.RpcException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

private const val SEED = 12

private val JUNK =
    listOf("null", "true", "-1", "0", "1.5", "1e400", "4294967297", "99999999999999999999", "\"\"", "\"x\"", "{}", "[]")
        .map(Json::parseToJsonElement)

private fun nodes(element: JsonElement): Int =
    1 +
        when (element) {
            is JsonObject -> element.values.sumOf(::nodes)
            is JsonArray -> element.sumOf(::nodes)
            else -> 0
        }

/** Replaces or removes the node at [target] in preorder, so deep fields are hit as often as shallow ones. */
private fun damage(
    element: JsonElement,
    target: Int,
    replacement: JsonElement?,
): JsonElement? {
    if (target == 0) return replacement
    var left = target - 1

    fun visit(child: JsonElement): JsonElement? {
        val size = nodes(child)
        val result = if (left in 0 until size) damage(child, left, replacement) else child
        left -= size
        return result
    }
    return when (element) {
        is JsonObject -> JsonObject(element.mapNotNull { (key, child) -> visit(child)?.let { key to it } }.toMap())
        is JsonArray -> JsonArray(element.mapNotNull(::visit))
        else -> element
    }
}

private fun signatureOf(transaction: JsonObject): String =
    transaction
        .getValue("transaction")
        .jsonObject
        .getValue("signatures")
        .jsonArray[0]
        .jsonPrimitive.content

/** R12: foreign data either parses or is refused in the documented way. */
class ForeignInputPropertyTest {
    @Test
    fun `a damaged transaction is read or reported as malformed`() =
        runTest {
            val originals =
                listOf(payment("a", 10).json(), fixtureTransaction("transfer-create-idempotent.json"))
                    .map { it to signatureOf(it) }
            val random = Random(SEED)
            repeat(20_000) { round ->
                val (original, signature) = originals.random(random)
                val replacement = if (random.nextInt(8) == 0) null else JUNK.random(random)
                val target = random.nextInt(1, nodes(original))
                val damaged = damage(original, target, replacement) as JsonObject
                val listing = Listing(signature, 0, Confirmation.Finalized, MERCHANT)
                try {
                    detectTransfers(damaged, listing, setOf(MERCHANT))
                } catch (_: RpcException.Malformed) {
                    // The documented refusal.
                } catch (e: Exception) {
                    throw AssertionError("seed $SEED round $round: $damaged", e)
                }
            }
        }

    @Test
    fun `a damaged URI is read or refused, and text survives encoding`() {
        val random = Random(SEED)
        val valid = "solana:$MERCHANT?amount=1.5&spl-token=$MERCHANT&label=Caf%C3%A9&memo=a+b"
        val alphabet = "%&=?:+.#/ 0123456789abcdefXYZ\u00e9\u202e\u0000"
        repeat(3_000) { round ->
            val text = StringBuilder(valid)
            repeat(random.nextInt(1, 6)) {
                val at = random.nextInt(text.length + 1)
                if (random.nextBoolean() && at < text.length) text.deleteCharAt(at)
                text.insert(at, alphabet.random(random))
            }
            try {
                TransferRequest.parse(text.toString())
            } catch (_: IllegalArgumentException) {
                // The documented refusal.
            } catch (e: Exception) {
                throw AssertionError("seed $SEED round $round: $text", e)
            }

            val label =
                buildString {
                    repeat(random.nextInt(0, 20)) {
                        val point = random.nextInt(0, 0x2_0000)
                        if (point !in 0xD800..0xDFFF) appendCodePoint(point)
                    }
                }
            val request = TransferRequest(MERCHANT, label = label)
            assertEquals(request, TransferRequest.parse(request.toUri()), "seed $SEED round $round")
        }
    }
}
