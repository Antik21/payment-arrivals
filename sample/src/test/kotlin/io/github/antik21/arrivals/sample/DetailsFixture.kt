package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.rpc.TransactionOutcome
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.WalletProblem
import io.github.antik21.arrivals.sample.model.DismissUi
import io.github.antik21.arrivals.sample.model.IssueUi
import io.github.antik21.arrivals.sample.model.OrderDetailsUi
import io.github.antik21.arrivals.sample.model.PendingRefundUi
import io.github.antik21.arrivals.sample.model.RefundProof
import io.github.antik21.arrivals.sample.model.RefundRecipientUi
import io.github.antik21.arrivals.sample.model.RefundStepUi
import io.github.antik21.arrivals.sample.model.RefundUi
import io.github.antik21.arrivals.sample.model.TransferRefundUi
import io.github.antik21.arrivals.sample.screen.DetailsViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
internal abstract class DetailsFixture {
    protected val harness = RefundHarness()

    @BeforeTest
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun reset() {
        Dispatchers.resetMain()
        harness.close()
    }

    protected suspend fun unanswered(units: ULong = 10_000_000u) {
        harness.seed()
        harness.answer = { SignResult.Unanswered(WalletProblem.Timeout) }
        harness.flow.send(order(), transfer(), usdc(units), null, harness.seen())
    }

    protected fun OrderDetailsUi.row() = transfers.single().refundState

    protected fun OrderDetailsUi.undetermined() = row() as? TransferRefundUi.Undetermined

    protected suspend fun refundFromFirst(
        model: DetailsViewModel,
        amount: String? = null,
    ) {
        model.startRefund("pay1")
        harness.page(model) { it.refund != null }
        amount?.let { model.amount(it) }
        model.sign()
        harness.page(model) { it.refund?.step is RefundStepUi.Sent }
        harness.outcome = TransactionOutcome.Landed
        harness.flow.resolve()
        model.closeRefund()
        harness.page(model) { page -> page.transfers.any { it.refunded != null } }
    }

    protected suspend fun secondForm(model: DetailsViewModel): RefundUi {
        model.startRefund("pay2")
        return harness.page(model) { it.refund != null }.refund!!
    }
}
