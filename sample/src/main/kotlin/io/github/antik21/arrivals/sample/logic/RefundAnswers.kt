package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.refund.RefundException
import io.github.antik21.arrivals.rpc.RpcException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.IOException

/** What sending a signed refund told. Only [Unconfirmed] leaves open that the node has it. */
enum class SendFailure { Unconfirmed, NoSolForFee, NotEnoughTokens, Refused }

// Runtime errors a fee payer without enough SOL gets, as a node reports them.
private val NO_SOL = setOf("AccountNotFound", "InvalidAccountForFee", "InsufficientFundsForFee")

// The token program's "insufficient funds" (1) from the instruction at [at].
private fun lacksFunds(at: Int) =
    buildJsonObject {
        putJsonArray("InstructionError") {
            add(at)
            addJsonObject { put("Custom", 1) }
        }
    }

// A node says this of a transaction it already has.
private const val ALREADY_TAKEN = "AlreadyProcessed"

/** A refusal is only what a node says about the transaction itself: a gateway or a broken answer is not one. */
internal fun IOException.sendFailure(createsTokenAccount: Boolean): SendFailure {
    val reason = (this as? RpcException.NodeError)?.transactionError
    if (reason == null || reason == ALREADY_TAKEN) return SendFailure.Unconfirmed
    return failureOf(reason, createsTokenAccount) ?: SendFailure.Refused
}

private fun failureOf(
    error: String,
    createsTokenAccount: Boolean,
): SendFailure? {
    if (error in NO_SOL) return SendFailure.NoSolForFee
    val json = runCatching { Json.parseToJsonElement(error) }.getOrNull() as? JsonObject ?: return null
    // Account 0 pays the fee: it would be left below the rent minimum.
    val rent = json["InsufficientFundsForRent"] as? JsonObject
    // Creating the receiver's token account, when needed, goes before the transfer of the tokens.
    val transfer = if (createsTokenAccount) 1 else 0
    return when {
        rent?.get("account_index") == JsonPrimitive(0) -> SendFailure.NoSolForFee
        json == lacksFunds(transfer) -> SendFailure.NotEnoughTokens
        createsTokenAccount && json == lacksFunds(0) -> SendFailure.NoSolForFee
        else -> null
    }
}

sealed interface RefundAttempt {
    data class Sent(
        val signature: String,
    ) : RefundAttempt

    /** Signed and recorded, but not known to be taken; the same bytes are sent again later. */
    data class NotAccepted(
        val signature: String,
        val why: SendFailure = SendFailure.Unconfirmed,
    ) : RefundAttempt

    data class NotSaved(
        val signed: Boolean,
    ) : RefundAttempt

    data object AlreadyOpen : RefundAttempt

    data object Damaged : RefundAttempt

    data object Busy : RefundAttempt

    /** A matching refund is on chain but not final, so it is not counted yet. */
    data object NotFinalYet : RefundAttempt

    /** The history could not be checked for an earlier refund; asking again goes ahead. */
    data object Unchecked : RefundAttempt

    /** Nothing was signed. */
    data class Refused(
        val problem: WalletProblem,
    ) : RefundAttempt

    data class Unanswered(
        val problem: WalletProblem,
    ) : RefundAttempt

    data object ChangedByWallet : RefundAttempt

    data class AddressRequired(
        val reason: RefundException.Reason,
    ) : RefundAttempt

    /** The refunds of the order are not what the person saw: nothing was built. */
    data object Outdated : RefundAttempt

    data class NotRefundable(
        val reason: RefundException.Reason,
    ) : RefundAttempt

    data object NodeUnavailable : RefundAttempt
}

/** The answer to "I found it, it was sent". */
enum class ReportAnswer {
    Taken,
    NotOnChain,
    Unreachable,

    /** A matching refund was seen that is not final yet. */
    Pending,

    /** The history was not read completely; saying it again is accepted. */
    Incomplete,
}

/** The answer to "it was not sent". */
enum class DismissAnswer { Closed, StillPossible, Landed, Unreachable, Pending, Incomplete }
