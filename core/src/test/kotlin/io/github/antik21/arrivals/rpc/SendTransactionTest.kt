package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.Signature
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val SIGNATURE = ByteArray(64) { (it + 1).toByte() }
private val MESSAGE = byteArrayOf(1, 0, 1, 9, 9)

class SendTransactionTest {
    private val node = FakeNode()
    private val signed = byteArrayOf(1) + SIGNATURE + MESSAGE

    // Computed outside the library from the bytes 1 to 64.
    private val signature =
        Signature("2Ana1pUpv2ZbMVkwF5FXapYeBEjdxDatLn7nvJkhgTSXbs59SyZSx866bXirPgj8QQVB57uxHJBG1YFvkRbFj4T")

    private fun answer(response: RpcHttpResponse) {
        node.intercept = { method, _ -> response.takeIf { method == "sendTransaction" } }
    }

    private fun accepted(value: String = signature.base58) = answer(FakeNode.answer(JsonPrimitive(value)))

    @Test
    fun `the signature is read from the bytes`() {
        assertEquals(signature, transactionSignature(signed))
        assertEquals(signature, transactionSignature(byteArrayOf(2) + SIGNATURE + SIGNATURE + MESSAGE))
    }

    @Test
    fun `base58 matches the SDK on addresses, leading zeros included`() {
        for (zeros in listOf(0, 1, 31, 32)) {
            val bytes = ByteArray(32) { if (it < zeros) 0 else (255 - it).toByte() }

            assertEquals(Address.of(bytes).base58, base58(bytes))
        }
    }

    @Test
    fun `bytes without every signature are refused and not sent`() =
        runTest {
            val empty = ByteArray(64)
            val cases =
                mapOf(
                    "nothing" to byteArrayOf(),
                    "no signature slot" to byteArrayOf(0) + MESSAGE,
                    "unsigned" to byteArrayOf(1) + empty + MESSAGE,
                    "half signed" to byteArrayOf(2) + SIGNATURE + empty + MESSAGE,
                    "cut short" to byteArrayOf(1) + SIGNATURE,
                    "version 1 layout" to byteArrayOf(0x81.toByte()) + SIGNATURE + MESSAGE,
                )
            cases.forEach { (name, bytes) ->
                assertFailsWith<IllegalArgumentException>(name) { node.client().sendTransaction(bytes) }
            }
            assertEquals(0, node.calls.size)
        }

    @Test
    fun `sends base64 with preflight on`() =
        runTest {
            accepted()

            assertEquals(signature, node.client().sendTransaction(signed))

            val base64 = Base64.getEncoder().encodeToString(signed)
            assertEquals(
                """["$base64",{"encoding":"base64","preflightCommitment":"confirmed"}]""",
                node.requests.last()["params"].toString(),
            )
        }

    @Test
    fun `bytes already processed count as sent`() =
        runTest {
            val message = "Transaction simulation failed: This transaction has already been processed"
            answer(FakeNode.rpcError(-32002, message))

            assertEquals(signature, node.client().sendTransaction(signed))
        }

    @Test
    fun `any other refusal is an error`() =
        runTest {
            answer(FakeNode.rpcError(-32002, "Transaction simulation failed: Blockhash not found"))

            assertFailsWith<RpcException.NodeError> { node.client().sendTransaction(signed) }
        }

    @Test
    fun `keeps the structured reason of a refusal`() =
        runTest {
            val cases =
                mapOf(
                    """{"err":"AccountNotFound","logs":[]}""" to "AccountNotFound",
                    """{"err":{"InstructionError":[0,{"Custom":1}]}}""" to """{"InstructionError":[0,{"Custom":1}]}""",
                    """{"err":null}""" to null,
                    """{"numSlotsBehind":3}""" to null,
                    "\"text\"" to null,
                )
            cases.forEach { (data, expected) ->
                val error = """{"code":-32002,"message":"refused","data":$data}"""
                answer(RpcHttpResponse(200, """{"jsonrpc":"2.0","error":$error,"id":1}"""))

                val refusal = assertFailsWith<RpcException.NodeError> { node.client().sendTransaction(signed) }

                assertEquals(expected, refusal.transactionError, data)
            }
        }

    @Test
    fun `another signature in the answer is malformed`() =
        runTest {
            accepted("something-else")

            assertFailsWith<RpcException.Malformed> { node.client().sendTransaction(signed) }
        }

    @Test
    fun `nothing is sent to another cluster`() =
        runTest {
            node.genesis = "mainnet"

            assertFailsWith<RpcException.WrongCluster> { node.client().sendTransaction(signed) }
            assertEquals(0, node.count("sendTransaction"))
        }
}
