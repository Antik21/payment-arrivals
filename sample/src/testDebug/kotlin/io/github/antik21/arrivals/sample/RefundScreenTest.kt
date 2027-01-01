package io.github.antik21.arrivals.sample

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.logic.RefundNote
import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.BeyondUi
import io.github.antik21.arrivals.sample.model.DamagedRefundUi
import io.github.antik21.arrivals.sample.model.DamagedState
import io.github.antik21.arrivals.sample.model.IssueUi
import io.github.antik21.arrivals.sample.model.OrderDetailsUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.model.PendingRefundUi
import io.github.antik21.arrivals.sample.model.RefundProof
import io.github.antik21.arrivals.sample.model.RefundRecipientUi
import io.github.antik21.arrivals.sample.model.RefundUi
import io.github.antik21.arrivals.sample.model.RefundedUi
import io.github.antik21.arrivals.sample.model.TestTags
import io.github.antik21.arrivals.sample.model.TransferRefundUi
import io.github.antik21.arrivals.sample.model.TransferUi
import io.github.antik21.arrivals.sample.model.UnreadPaymentUi
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsActions
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsScreen
import io.github.antik21.arrivals.sample.ui.details.OrderDetailsState
import io.github.antik21.arrivals.sample.ui.details.RefundActions
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class RefundScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val dismissed = mutableListOf<String>()
    private val reported = mutableListOf<String>()

    private var plain = 0
    private var beyond = 0

    private fun show(
        refund: TransferRefundUi,
        issues: List<IssueUi> = emptyList(),
        form: RefundUi? = null,
        refunded: RefundedUi? = null,
        unread: List<UnreadPaymentUi> = emptyList(),
        transfers: Boolean = true,
    ) {
        val transfer = TransferUi("sig", AmountUi("2", "USDC"), null, null, true, refund, refunded = refunded)
        val order =
            OrderDetailsUi("1", AmountUi("2", "USDC"), null, "to", "r", "c", "e", OrderStatusUi.Unknown)
                .copy(
                    transfers = listOfNotNull(transfer.takeIf { transfers }),
                    issues = issues,
                    refund = form,
                    unread = unread,
                )
        val actions =
            OrderDetailsActions(
                onBack = {},
                onShareReceipt = {},
                onStartRefund = {},
                refund = RefundActions({}, {}, { plain++ }, {}, { beyond++ }),
                onCopy = {},
                onDismissRefund = { dismissed += it },
                onReportRefundSent = { reported += it },
            )
        compose.setContent {
            ArrivalsTheme { OrderDetailsScreen(OrderDetailsState.Content(order), actions) }
        }
    }

    private fun click(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()

    @Test
    fun sayingItWasNotSentNeedsASecondYes() {
        show(TransferRefundUi.Undetermined("r1", null, canDismiss = true))

        click(TestTags.REFUND_DISMISS)
        assertEquals(emptyList(), dismissed)
        compose.onNodeWithTag(TestTags.DISMISS_CONFIRM).performClick()

        assertEquals(listOf("r1"), dismissed)
        assertEquals(emptyList(), reported)
    }

    @Test
    fun beforeTheBlockhashIsDeadOnlyFoundIsOffered() {
        show(TransferRefundUi.Undetermined("r1", null))

        compose.onNodeWithTag(TestTags.REFUND_DISMISS).assertDoesNotExist()
        click(TestTags.REFUND_FOUND)
        compose.onNodeWithTag(TestTags.FOUND_CONFIRM).performClick()

        assertEquals(listOf("r1"), reported)
        assertEquals(emptyList(), dismissed)
    }

    @Test
    fun anOpenRefundOfAPaymentNotReadAgainCanStillBeAnswered() {
        val unread = UnreadPaymentUi("sig", TransferRefundUi.Undetermined("r9", null), RefundedUi("1 USDC"))
        show(TransferRefundUi.Available, unread = listOf(unread), transfers = false)

        compose.onNodeWithTag(TestTags.UNREAD_PAYMENT).assertExists()
        compose.onNodeWithTag(TestTags.START_REFUND).assertDoesNotExist()
        click(TestTags.REFUND_FOUND)
        compose.onNodeWithTag(TestTags.FOUND_CONFIRM).performClick()

        assertEquals(listOf("r9"), reported)
    }

    @Test
    fun aTransferThatIsNotFinalHasNoRefundButton() {
        show(TransferRefundUi.AwaitingFinality)

        compose.onNodeWithTag(TestTags.START_REFUND).assertDoesNotExist()
    }

    @Test
    fun theNoticeLeadsToTheChoices() {
        show(
            TransferRefundUi.Undetermined("r1", null),
            listOf(IssueUi.Overpaid("sig", "2.00 USDC", pending = PendingRefundUi("sig", unresolved = true))),
        )
        compose.onNodeWithTag(TestTags.REFUND_FOUND).assertIsNotDisplayed()

        click(TestTags.ISSUE_CHOICES)

        compose.onNodeWithTag(TestTags.REFUND_FOUND).assertIsDisplayed()
    }

    @Test
    fun sayingItWasFoundNeedsASecondYes() {
        show(TransferRefundUi.Undetermined("r1", null, amount = "2.00 USDC", destination = "FullAddress"))

        click(TestTags.REFUND_FOUND)
        assertEquals(emptyList(), reported)
        // The amount and the whole address stand apart from the sentences, each in its own node.
        compose.onNode(hasText("2.00\u00A0USDC") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose.onNode(hasContentDescription("FullAddress") and hasAnyAncestor(isDialog())).assertExists()
        click(TestTags.FOUND_CONFIRM)

        assertEquals(listOf("r1"), reported)
    }

    @Test
    fun aStuckNodeIsSaidInsteadOfWaiting() {
        show(TransferRefundUi.Undetermined("r1", null, bounded = true, notes = setOf(RefundNote.Offline)))

        compose.onNodeWithText("cannot give an answer", substring = true).assertExists()
        compose.onNodeWithText("usually two minutes", substring = true).assertDoesNotExist()
        compose.onNodeWithTag(TestTags.REFUND_DISMISS).assertDoesNotExist()
    }

    @Test
    fun theDialogSaysThatTheHistoryWasNotReadCompletely() {
        show(TransferRefundUi.Undetermined("r1", null, canDismiss = true, notes = setOf(RefundNote.HistoryUnread)))

        click(TestTags.REFUND_DISMISS)

        compose
            .onAllNodesWithText("not read completely", substring = true)
            .assertCountEquals(2)
    }

    @Test
    fun givingBackThePaymentItselfIsAskedInADialog() {
        val form =
            RefundUi("sig", "10", "USDC", RefundRecipientUi.Known("to"), beyond = BeyondUi.Returned("10.00 USDC"))
        show(TransferRefundUi.Available, form = form)

        click(TestTags.REFUND_SIGN)
        assertEquals(0, plain + beyond)
        click(TestTags.BEYOND_CONFIRM)

        assertEquals(1, beyond)
        assertEquals(0, plain)
    }

    @Test
    fun theNoticeOfARefundUnderWaySaysNotToSendAgain() {
        val pending = PendingRefundUi("sig", unresolved = false)
        show(TransferRefundUi.InProgress(null), listOf(IssueUi.Overpaid("sig", "2.00 USDC", pending = pending)))

        compose.onNodeWithText("not settled yet. Do not send this money again", substring = true).assertExists()
        compose.onNodeWithText("Refund the difference", substring = true).assertDoesNotExist()
    }

    @Test
    fun aRefundThatCouldNotBeCheckedIsNotCalledUnderWay() {
        show(TransferRefundUi.InProgress(null, setOf(RefundNote.CheckFailed)))

        compose.onNodeWithText("could not check what became of it", substring = true).assertExists()
        compose.onNodeWithText("The app could not check this refund", substring = true).assertExists()
        compose.onNodeWithText("under way", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Refund on its way").assertDoesNotExist()
        compose.onNodeWithText("Needs action").assertExists()
    }

    @Test
    fun beforeItsFirstCheckARefundIsOnlySaidToHaveBeenStarted() {
        show(TransferRefundUi.InProgress("5igRefund"))

        compose.onNodeWithText("A refund was started. Its outcome is not checked yet", substring = true).assertExists()
        compose.onNodeWithText("under way", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Refund on its way").assertDoesNotExist()
        compose.onNodeWithText("Refund started").assertExists()
    }

    @Test
    fun aCheckedRefundIsUnderWay() {
        show(TransferRefundUi.InProgress("5igRefund", setOf(RefundNote.Checked)))

        compose.onNodeWithText("A refund of this transfer is under way", substring = true).assertExists()
        compose.onNodeWithText("Refund on its way").assertExists()
        compose.onNodeWithTag(TestTags.REFUND_NOTE).assertDoesNotExist()
    }

    @Test
    fun aRefundedLatePaymentNoLongerAsksForARefund() {
        show(TransferRefundUi.Refunded("2.00 USDC"), listOf(IssueUi.LatePayment("sig", settled = true)))

        compose.onNodeWithText("Nothing more to do", substring = true).assertExists()
        compose.onNodeWithText("The shop decides", substring = true).assertDoesNotExist()
    }

    @Test
    fun theFoundDialogWarnsThatOneIsAlreadyCounted() {
        show(TransferRefundUi.Undetermined("r1", null, counted = 1))

        click(TestTags.REFUND_FOUND)

        compose.onNodeWithText("Confirm only if the wallet shows a second one", substring = true).assertExists()
    }

    @Test
    fun theCaptionNamesThePartThatRestsOnAWord() {
        val refunded = RefundedUi("3.00 USDC", RefundProof.Stated, stated = "1.00 USDC")
        show(TransferRefundUi.Refunded("3.00 USDC", RefundProof.Stated), refunded = refunded)

        val caption = "Refunded 3.00\u00A0USDC, 1.00\u00A0USDC of it as you stated"
        compose.onNodeWithText(caption).assertExists()
    }

    @Test
    fun aDamagedRecordIsShownWithItsAmountAndStateBeforeSigning() {
        val damaged = BeyondUi.Damaged(listOf(DamagedRefundUi("4.00 USDC", DamagedState.Open)))
        val form = RefundUi("sig", "2", "USDC", RefundRecipientUi.Known("to"), beyond = damaged)
        show(TransferRefundUi.Available, form = form)

        click(TestTags.REFUND_SIGN)

        compose.onNodeWithTag(TestTags.BEYOND_CONFIRM).assertExists()
        assert(
            compose.onAllNodesWithText("asked and not confirmed", substring = true).fetchSemanticsNodes().isNotEmpty(),
        )
        assertEquals(0, plain + beyond)
    }

    @Test
    fun theDialogSaysThatAnUnconfirmedDamagedRefundCanStillGoThrough() {
        val damaged = BeyondUi.Damaged(listOf(DamagedRefundUi("4.00 USDC", DamagedState.Open)))
        val form = RefundUi("sig", "2", "USDC", RefundRecipientUi.Known("to"), beyond = damaged)
        show(TransferRefundUi.Available, form = form)

        click(TestTags.REFUND_SIGN)

        assert(compose.onAllNodesWithText("can still go through", substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun aCardWithoutAMemoShowsNoEmptyField() {
        show(TransferRefundUi.Undetermined("r1", null))

        compose.onNodeWithText("Memo", substring = false).assertDoesNotExist()
    }

    @Test
    fun twoAssetsOfOneTransactionAreTwoRows() {
        val usdc = TransferUi("sig", AmountUi("2", "USDC"), null, null, true, TransferRefundUi.Available)
        val sol = usdc.copy(amount = AmountUi("1", "SOL"), refundState = TransferRefundUi.Manual, payment = false)
        val order =
            OrderDetailsUi("1", AmountUi("2", "USDC"), null, "to", "r", "c", "e", OrderStatusUi.Unknown)
                .copy(transfers = listOf(sol, usdc))
        val started = mutableListOf<String>()
        val actions =
            OrderDetailsActions(
                onBack = {},
                onShareReceipt = {},
                onStartRefund = { started += it },
                refund = RefundActions({}, {}, {}, {}, {}),
                onCopy = {},
                onDismissRefund = {},
                onReportRefundSent = {},
            )
        compose.setContent { ArrivalsTheme { OrderDetailsScreen(OrderDetailsState.Content(order), actions) } }

        compose.onNodeWithText("SOL", substring = true).assertExists()
        click(TestTags.START_REFUND)

        assertEquals(listOf("sig"), started)
    }
}
