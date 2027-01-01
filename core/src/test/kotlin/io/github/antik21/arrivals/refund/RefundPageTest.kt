package io.github.antik21.arrivals.refund

import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.MERCHANT
import io.github.antik21.arrivals.PAYER
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.USDC
import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.TOO_LARGE
import io.github.antik21.arrivals.usdc
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Anybody can write to the sender's account, and so make a page of its history too large to take. */
class RefundPageTest {
    private val node = FakeNode()
    private val query = SentRefundQuery(MERCHANT, USDC, PAYER, usdc("2.5"), MEMO, START, emptySet())

    @Test
    fun `a page too large to take is asked for in smaller ones and nothing is skipped`() =
        runTest {
            node.add(sent("oldest"))
            (1..9).forEach { node.add(sent("junk$it", memos = listOf("junk"))) }
            node.add(sent("newest"))
            node.intercept = { method, _ ->
                val options =
                    node.requests
                        .last()["params"]
                        ?.jsonArray
                        ?.getOrNull(1)
                val limit =
                    options
                        ?.jsonObject
                        ?.get("limit")
                        ?.jsonPrimitive
                        ?.int
                if (method == "getSignaturesForAddress" && limit!! > 2) {
                    throw RpcException.Malformed("$TOO_LARGE: by this node's measure")
                }
                null
            }
            val finder = RefundFinder(node.client(), 1000, maxPages = 2)
            val found = mutableListOf<String>()
            var before: String? = null
            do {
                val search = finder.find(query, before)
                if (search is RefundSearch.Found) found += search.refunds.map { it.signature.name }
                val unfinished =
                    when (search) {
                        is RefundSearch.Found -> search.unfinished
                        is RefundSearch.NothingSeen -> search.unfinished
                    }
                assertEquals(null, unfinished?.failure)
                before = unfinished?.resumeBefore
            } while (before != null)

            assertEquals(listOf("newest", "oldest"), found)
        }
}
