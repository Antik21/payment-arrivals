package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.sample.logic.Faults
import io.github.antik21.arrivals.sample.logic.REFUND_PACE
import io.github.antik21.arrivals.sample.logic.answerOrNull
import io.github.antik21.arrivals.sample.logic.faultSink
import io.github.antik21.arrivals.sample.logic.refundWatch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** What nobody expected: an exception is survived, an Error is not, and a log tells no secrets. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class UnexpectedTest {
    private val reported = mutableListOf<Throwable>()
    private var crashed: Throwable? = null
    private val thread = Thread.currentThread()
    private val handler = thread.uncaughtExceptionHandler
    private val sink = Faults.sink

    @BeforeTest
    fun catch() {
        thread.setUncaughtExceptionHandler { _, error -> crashed = error }
    }

    @AfterTest
    fun restore() {
        thread.uncaughtExceptionHandler = handler
        Faults.sink = sink
    }

    private fun graph(): Graph {
        val cluster = Cluster("devnet", "http://127.0.0.1:1", Cluster.DEVNET.genesisHash)
        val graph = Graph(RuntimeEnvironment.getApplication(), Endpoint(cluster, Token.DEVNET_USDC))
        Faults.sink = { reported += it }
        return graph
    }

    @Test
    fun anErrorInAnAppCoroutineEndsTheAppInsteadOfLeavingItHalfAlive() {
        val error = StackOverflowError()

        graph().scope.launch { throw error }

        assertSame(error, crashed)
    }

    @Test
    fun anExceptionInAnAppCoroutineIsReportedAndSurvived() {
        val graph = graph()

        graph.scope.launch { error("bug") }

        assertNull(crashed)
        assertEquals("bug", reported.single().message)
    }

    @Test
    fun aReleaseLogNamesTheFailureAndThePlaceButNoMessage() {
        val secret = "https://node.example/?api-key=SECRET 4Nd1mBQtrMJVYVfKf2PJy9NZUZdTAsp7D4xWLs4gDB4T"
        var line = ""
        var attached: Throwable? = null

        faultSink(debug = false) { message, error ->
            line = message
            attached = error
        }(IllegalStateException(secret, RuntimeException(secret)))

        assertContains(line, "java.lang.IllegalStateException")
        assertContains(line, "UnexpectedTest")
        assertFalse("SECRET" in line || "4Nd1" in line || "node.example" in line, line)
        assertNull(attached)
    }

    @Test
    fun cancellingWhileSomethingIsAskedDoesNotGoOnWithoutTheAnswer() =
        runTest {
            Faults.sink = { reported += it }
            var wentOn = false
            val job =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    answerOrNull { awaitCancellation() }
                    wentOn = true
                }

            job.cancelAndJoin()

            assertFalse(wentOn)
            assertTrue(reported.isEmpty())
        }

    @Test
    fun theRefundWatchOutlivesARoundThatThrows() =
        runTest {
            Faults.sink = { reported += it }
            var rounds = 0
            val watch =
                refundWatch(backgroundScope) {
                    rounds++
                    error("bug")
                }

            watch.acquire()
            // The pace does not grow: a refund can be proven lost only for about a minute.
            advanceTimeBy(REFUND_PACE.toMillis() * 20)

            assertTrue(rounds in 15..21, "$rounds rounds")
        }
}
