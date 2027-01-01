package io.github.antik21.arrivals

import kotlinx.coroutines.test.runTest
import java.time.Clock
import java.time.Duration
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AmountAndAddressTest {
    @Test
    fun `parses user units exactly`() {
        assertEquals(1_500_000uL, TokenAmount.parse("1.5", 6).baseUnits)
        assertEquals(1uL, TokenAmount.parse("0.000001", 6).baseUnits)
        assertEquals(100_000uL, TokenAmount.parse("0.1", 6).baseUnits)
        assertEquals(7uL, TokenAmount.parse("7", 0).baseUnits)
    }

    @Test
    fun `refuses text that is not a plain decimal or is too precise`() {
        listOf("", ".5", "1.", "1e3", "-1", "+1", " 1", "1,5", "1.0000000", "0x10", "١").forEach {
            assertFailsWith<IllegalArgumentException>(it) { TokenAmount.parse(it, 6) }
        }
    }

    @Test
    fun `accepts the u64 maximum and refuses one above`() {
        assertEquals(ULong.MAX_VALUE, TokenAmount.parse("18446744073709.551615", 6).baseUnits)
        assertEquals("18446744073709.551615", TokenAmount(ULong.MAX_VALUE, 6).toDecimalString())
        assertFailsWith<IllegalArgumentException> { TokenAmount.parse("18446744073709.551616", 6) }
        assertFailsWith<IllegalArgumentException> { TokenAmount.parse("18446744073710", 6) }
    }

    @Test
    fun `formats without exponent or trailing zeros`() {
        assertEquals("0", TokenAmount(0uL, 6).toDecimalString())
        assertEquals("0.000001", TokenAmount(1uL, 6).toDecimalString())
        assertEquals("10", TokenAmount(10_000_000uL, 6).toDecimalString())
        assertEquals("12", TokenAmount(12uL, 0).toDecimalString())
    }

    @Test
    fun `addresses must be 32 bytes of base58`() {
        assertFailsWith<IllegalArgumentException> { Address("") }
        assertFailsWith<IllegalArgumentException> { Address("abc") }
        assertFailsWith<IllegalArgumentException> { Address(MERCHANT.base58 + "1") }
        assertFailsWith<IllegalArgumentException> { Address("0".repeat(44)) }
        assertEquals("11111111111111111111111111111111", Address("11111111111111111111111111111111").base58)
    }

    @Test
    fun `derives the associated token accounts devnet uses`() =
        runTest {
            assertEquals(MERCHANT_ATA, associatedTokenAddress(MERCHANT, USDC.mint))
            assertEquals(PAYER_ATA, associatedTokenAddress(PAYER, USDC.mint))
        }

    @Test
    fun `wallets are on the curve and derived accounts are not`() {
        assertTrue(MERCHANT.isOnCurve())
        assertTrue(PAYER.isOnCurve())
        assertFalse(MERCHANT_ATA.isOnCurve())
        assertFalse(PAYER_ATA.isOnCurve())
    }

    @Test
    fun `orders get their reference and times from the injected sources`() {
        val factory =
            OrderFactory(clock = Clock.fixed(START, ZoneOffset.UTC), random = { size -> ByteArray(size) { 7 } })
        val created = factory.create("a", MERCHANT, USDC, "1", Duration.ofMinutes(5))

        assertEquals(Address.of(ByteArray(32) { 7 }), created.reference)
        assertEquals(START, created.createdAt)
        assertEquals(START.plusSeconds(300), created.expiresAt)
    }

    @Test
    fun `secure references differ`() {
        val random = SecureRandomSource()
        assertFalse(random.bytes(32).contentEquals(random.bytes(32)))
    }

    @Test
    fun `an order refuses values that could never be paid`() {
        assertFailsWith<IllegalArgumentException> { order(amount = "0") }
        assertFailsWith<IllegalArgumentException> { order(id = " ") }
        assertFailsWith<IllegalArgumentException> { order().copy(amount = TokenAmount(1uL, 9)) }
        assertFailsWith<IllegalArgumentException> { order().copy(expiresAt = START) }
    }
}
