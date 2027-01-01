package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import io.github.antik21.arrivals.sample.data.RoomNoticeStore
import io.github.antik21.arrivals.sample.data.RoomOrderStore
import io.github.antik21.arrivals.sample.data.RoomRefundStore
import io.github.antik21.arrivals.sample.data.RoomScanStore
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.NodeFailure
import io.github.antik21.arrivals.scan.Scanner
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Through the library: what a round reports for a node that says nothing, and for one that says no. */
@RunWith(RobolectricTestRunner::class)
class NodeFailureTest {
    private val database = openDatabase("failure.db")
    private var requests = 0
    private var answer: () -> RpcHttpResponse = { throw IOException("timeout") }

    @After
    fun close() = database.close()

    private suspend fun board(): Board {
        val store = RoomScanStore(database)
        val rpc =
            RpcClient(Cluster("devnet", "http://127.0.0.1:1", Cluster.DEVNET.genesisHash), {
                requests++
                answer()
            })
        val scanner = Scanner(rpc, store)
        val clock = TestClock()
        val board =
            Board(
                RoomOrderStore(database),
                RoomNoticeStore(database),
                RoomRefundStore(database),
                scanner::scan,
                scanner::stored,
                OrderFactory(clock),
                clock,
                clock,
                { "o1" },
            )
        board.create(WALLET, Token.DEVNET_USDC, "1", null)
        return board
    }

    private fun roundAgainst(node: () -> RpcHttpResponse) =
        runBlocking {
            val board = board()
            answer = node
            requests = 0
            board.poll().failure to requests
        }

    @Test
    fun aNodeThatGivesNoAnswerIsSilentAndCostsOneRequestARound() {
        assertEquals(NodeFailure.Silent to 1, roundAgainst { throw IOException("timeout") })
    }

    // The node's network is checked once; after that a round asks about addresses.
    @Test
    fun aNodeThatGoesSilentOrRefusesAfterItWasVerified() =
        runBlocking {
            val board = board()
            answer = { RpcHttpResponse(200, """{"jsonrpc":"2.0","id":1,"result":"${Cluster.DEVNET.genesisHash}"}""") }
            board.poll()
            val asked =
                listOf<() -> RpcHttpResponse>(
                    { throw IOException("timeout") },
                    { RpcHttpResponse(429, "") },
                    { RpcHttpResponse(503, "") },
                ).map { node ->
                    answer = node
                    requests = 0
                    board.poll().failure to requests
                }

            assertEquals(
                // Silence and a rate limit end the scan at once; an HTTP error is met once for each address.
                listOf(NodeFailure.Silent to 1, NodeFailure.Refusing to 1, NodeFailure.Refusing to 3),
                asked,
            )
        }

    @Test
    fun aRateLimitWithoutASaidTimeIsStillKnownAsOne() =
        runBlocking {
            val board = board()
            answer = { RpcHttpResponse(429, "") }

            assertTrue(board.poll().limited)
        }

    @Test
    fun aRateLimitIsARefusal() {
        assertEquals(NodeFailure.Refusing to 1, roundAgainst { RpcHttpResponse(429, "") })
    }

    @Test
    fun anHttpErrorIsARefusal() {
        assertEquals(NodeFailure.Refusing to 1, roundAgainst { RpcHttpResponse(503, "") })
    }

    @Test
    fun anAnswerThatMakesNoSenseIsNeither() {
        assertEquals(NodeFailure.Other to 1, roundAgainst { RpcHttpResponse(200, "<html>") })
    }
}
