package io.github.antik21.arrivals

import io.github.antik21.arrivals.reconcile.Issue
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.rpc.RpcException
import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ReviewedTypesTest {
    @Test
    fun `types that may grow do not let a when go without else`() {
        listOf(Issue::class.java, RpcException::class.java).forEach {
            assertTrue(Modifier.isAbstract(it.modifiers) && !it.isInterface && !it.isSealed, it.name)
        }
        // An application should decide every status.
        assertTrue(OrderStatus::class.java.isSealed)
    }

    @Test
    fun `a signature is 64 bytes of base58`() {
        val real = "2Ana1pUpv2ZbMVkwF5FXapYeBEjdxDatLn7nvJkhgTSXbs59SyZSx866bXirPgj8QQVB57uxHJBG1YFvkRbFj4T"
        assertEquals(real, Signature(real).base58)
        assertEquals("1".repeat(64), Signature("1".repeat(64)).base58)

        val refused =
            listOf("", "1".repeat(63), "1".repeat(65), "z".repeat(88), "4".repeat(87) + "0", MERCHANT.base58)
        refused.forEach { text ->
            val message = assertFailsWith<IllegalArgumentException>(text) { Signature(text) }.message.orEmpty()
            assertTrue(text.isEmpty() || text !in message)
        }
    }

    @Test
    fun `amounts add, subtract and compare exactly or throw`() {
        val one = usdc("1")
        assertEquals(usdc("1.5"), one + usdc("0.5"))
        assertEquals(usdc("0.5"), one - usdc("0.5"))
        assertTrue(one > usdc("0.999999") && one <= usdc("1"))

        val most = TokenAmount(ULong.MAX_VALUE, 6)
        assertFailsWith<ArithmeticException> { most + one }
        assertFailsWith<ArithmeticException> { usdc("0.5") - one }
        val other = TokenAmount(1u, 9)
        assertFailsWith<IllegalArgumentException> { one + other }
        assertFailsWith<IllegalArgumentException> { one - other }
        assertFailsWith<IllegalArgumentException> { one < other }
    }
}
