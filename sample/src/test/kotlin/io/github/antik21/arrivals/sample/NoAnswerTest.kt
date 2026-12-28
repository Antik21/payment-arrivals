package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.model.RefundProblem
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A request can arrive and its answer be lost: nothing may suggest that the node did not get it. */
@RunWith(RobolectricTestRunner::class)
class NoAnswerTest {
    @Test
    fun aSendWithoutAnAnswerDoesNotClaimTheNodeWasNotReached() {
        val text = RuntimeEnvironment.getApplication().getString(RefundProblem.Unconfirmed.message)

        assertFalse("could not be reached" in text, text)
        assertTrue("No clear answer" in text, text)
        assertTrue("may have been sent" in text, text)
    }
}
