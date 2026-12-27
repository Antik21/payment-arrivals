package io.github.antik21.arrivals.request

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.reference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

// Vectors copied from the Solana Pay v1 SPEC.md examples.
private const val RECIPIENT = "mvines9iiHiQTysrwkJjGf2gb9Ex9jXJX8ns3qwf2kN"
private const val ONE_SOL =
    "solana:$RECIPIENT?amount=1&label=Michael&message=Thanks%20for%20all%20the%20fish&memo=OrderId12345"
private const val SPL = "solana:$RECIPIENT?amount=0.01&spl-token=EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
private const val NO_AMOUNT = "solana:$RECIPIENT?label=Michael"

class TransferRequestTest {
    @Test
    fun `reads and writes the SOL vector`() {
        val request = TransferRequest.parse(ONE_SOL)

        assertEquals(Address(RECIPIENT), request.recipient)
        assertEquals("1", request.amount)
        assertEquals(null, request.splToken)
        assertEquals("Michael", request.label)
        assertEquals("Thanks for all the fish", request.message)
        assertEquals("OrderId12345", request.memo)
        assertEquals(ONE_SOL, request.toUri())
    }

    @Test
    fun `reads and writes the token and amountless vectors`() {
        assertEquals("EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v", TransferRequest.parse(SPL).splToken?.base58)
        assertEquals(SPL, TransferRequest.parse(SPL).toUri())
        assertEquals(null, TransferRequest.parse(NO_AMOUNT).amount)
        assertEquals(NO_AMOUNT, TransferRequest.parse(NO_AMOUNT).toUri())
    }

    @Test
    fun `encodes spaces as percent twenty and reads plus as a space`() {
        val request = TransferRequest(Address(RECIPIENT), label = "My Shop+1 &x=ü")

        assertEquals("solana:$RECIPIENT?label=My%20Shop%2B1%20%26x%3D%C3%BC", request.toUri())
        assertEquals(request, TransferRequest.parse(request.toUri()))
        assertEquals("My Shop+1", TransferRequest.parse("solana:$RECIPIENT?label=My+Shop%2B1").label)
    }

    @Test
    fun `keeps references in order`() {
        val request = TransferRequest(Address(RECIPIENT), references = listOf(reference(9), reference(3)))

        assertEquals(request, TransferRequest.parse(request.toUri()))
    }

    @Test
    fun `an order becomes a request with its reference`() {
        val order = order(amount = "0.5")
        val expected = "solana:${order.recipient}?amount=0.5&spl-token=${order.token.mint}&reference=${order.reference}"

        assertEquals(expected, order.toTransferRequest().toUri())
    }

    @Test
    fun `refuses malformed requests`() {
        listOf(
            "bitcoin:$RECIPIENT",
            "solana:https%3A%2F%2Fexample.com%2Fpay",
            "solana:",
            "solana:$RECIPIENT?amount=1e3",
            "solana:$RECIPIENT?amount=.5",
            "solana:$RECIPIENT?amount=",
            "solana:$RECIPIENT?amount=1&amount=2",
            "solana:$RECIPIENT?spl-token=nope",
            "solana:$RECIPIENT?reference=nope",
            "solana:$RECIPIENT?label=%zz",
            "solana:$RECIPIENT&label=Michael",
        ).forEach { assertFailsWith<IllegalArgumentException>(it) { TransferRequest.parse(it) } }
    }
}
