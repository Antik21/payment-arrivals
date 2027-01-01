package io.github.antik21.arrivals.reconcile

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer

/** Where an order stands. */
public sealed interface OrderStatus {
    /** Nothing valid yet and the order has not expired. */
    public data object AwaitingPayment : OrderStatus

    /** Nothing valid and the expiry time has passed. */
    public data object Expired : OrderStatus

    /** Valid transfers sum to less than the amount, also after expiry. */
    public class PartiallyPaid(
        public val received: TokenAmount,
        public val missing: TokenAmount,
    ) : OrderStatus {
        override fun equals(other: Any?): Boolean =
            other is PartiallyPaid && received == other.received && missing == other.missing

        override fun hashCode(): Int = listOf(received, missing).hashCode()

        override fun toString(): String = "PartiallyPaid(received=$received, missing=$missing)"
    }

    /** The amount is covered or exceeded. [confirmation] is Finalized once finalized transfers alone cover it. */
    public class Paid(
        public val confirmation: Confirmation,
    ) : OrderStatus {
        override fun equals(other: Any?): Boolean = other is Paid && confirmation == other.confirmation

        override fun hashCode(): Int = confirmation.hashCode()

        override fun toString(): String = "Paid(confirmation=$confirmation)"
    }

    /** The order's history was not read completely and what was read does not cover it. Not the same as unpaid. */
    public data object Unknown : OrderStatus
}

/**
 * Something a person should look at. Signatures identify the transaction concerned.
 *
 * Later releases may add issues: so a `when` over them needs an `else` that shows the order to a person.
 */
public abstract class Issue internal constructor() {
    /** The transfer that covered the order brought [excess] too much: refund the difference. */
    public class Overpaid(
        public val signature: Signature,
        public val excess: TokenAmount,
    ) : Issue() {
        override fun equals(other: Any?): Boolean =
            other is Overpaid && signature == other.signature && excess == other.excess

        override fun hashCode(): Int = listOf(signature, excess).hashCode()

        override fun toString(): String = "Overpaid(signature=$signature, excess=$excess)"
    }

    /** A further transfer after the order was covered: refund it. */
    public class DuplicatePayment(
        public val signature: Signature,
        public val amount: TokenAmount,
    ) : Issue() {
        override fun equals(other: Any?): Boolean =
            other is DuplicatePayment && signature == other.signature && amount == other.amount

        override fun hashCode(): Int = listOf(signature, amount).hashCode()

        override fun toString(): String = "DuplicatePayment(signature=$signature, amount=$amount)"
    }

    /**
     * Block time after expiry. It still counts; the receiver accepts or refunds.
     *
     * This compares the chain's clock with [io.github.antik21.arrivals.PaymentOrder.expiresAt], which came from the
     * device's clock: a device running behind makes a payment in time look late (see `RpcClient.clusterTime`).
     */
    public class LatePayment(
        public val signature: Signature,
    ) : Issue() {
        override fun equals(other: Any?): Boolean = other is LatePayment && signature == other.signature

        override fun hashCode(): Int = signature.hashCode()

        override fun toString(): String = "LatePayment(signature=$signature)"
    }

    /** Arrived under this reference but cannot pay the order: refund by hand. */
    public class WrongAsset(
        public val signature: Signature,
        public val asset: Asset,
        public val amount: TokenAmount,
    ) : Issue() {
        override fun equals(other: Any?): Boolean =
            other is WrongAsset && signature == other.signature && asset == other.asset && amount == other.amount

        override fun hashCode(): Int = listOf(signature, asset, amount).hashCode()

        override fun toString(): String = "WrongAsset(signature=$signature, asset=$asset, amount=$amount)"
    }

    /** One transaction names several orders and is credited to none: review by hand. */
    public class Ambiguous(
        public val signature: Signature,
    ) : Issue() {
        override fun equals(other: Any?): Boolean = other is Ambiguous && signature == other.signature

        override fun hashCode(): Int = signature.hashCode()

        override fun toString(): String = "Ambiguous(signature=$signature)"
    }
}

/** [transfers] are every transfer under the order's reference, oldest first, ambiguous ones included. */
public class OrderResult(
    public val status: OrderStatus,
    issues: List<Issue>,
    transfers: List<ObservedTransfer>,
) {
    public val issues: List<Issue> = issues.toList()
    public val transfers: List<ObservedTransfer> = transfers.toList()

    override fun equals(other: Any?): Boolean =
        other is OrderResult && status == other.status && issues == other.issues && transfers == other.transfers

    override fun hashCode(): Int = listOf(status, issues, transfers).hashCode()

    override fun toString(): String = "OrderResult(status=$status, issues=$issues, transfers=$transfers)"
}

/**
 * A transfer no order can claim: it names no known reference, or one of an order with another wallet.
 * [candidateOrderIds] miss exactly this amount; nothing is attached to them.
 */
public class StrayTransfer(
    public val transfer: ObservedTransfer,
    candidateOrderIds: List<String>,
) {
    public val candidateOrderIds: List<String> = candidateOrderIds.toList()

    override fun equals(other: Any?): Boolean =
        other is StrayTransfer && transfer == other.transfer && candidateOrderIds == other.candidateOrderIds

    override fun hashCode(): Int = listOf(transfer, candidateOrderIds).hashCode()

    override fun toString(): String = "StrayTransfer(transfer=$transfer, candidateOrderIds=$candidateOrderIds)"
}

/**
 * A transfer under the reference of an order closed with `Scanner.close`, that the result given to `close` did not
 * show. It may be a further payment or one first read after closing: show it to a person.
 *
 * One entry per transfer, however many closed orders it names: it is one sum of money, refunded at most once.
 * [references] are theirs; closing any of them again with a result that shows the transfer settles the entry.
 */
public class ClosedPayment(
    references: Set<Address>,
    public val transfer: ObservedTransfer,
) {
    public val references: Set<Address> = references.toSet()

    override fun equals(other: Any?): Boolean =
        other is ClosedPayment && references == other.references && transfer == other.transfer

    override fun hashCode(): Int = listOf(references, transfer).hashCode()

    override fun toString(): String = "ClosedPayment(references=$references, transfer=$transfer)"
}

/**
 * [orders] is keyed by order id. Transfers of closed orders are never offered to another order; those not counted
 * when their order was closed are [closedPayments].
 */
public class ReconciliationResult(
    orders: Map<String, OrderResult>,
    strayTransfers: List<StrayTransfer>,
    closedPayments: List<ClosedPayment> = emptyList(),
) {
    public val orders: Map<String, OrderResult> = orders.toMap()
    public val strayTransfers: List<StrayTransfer> = strayTransfers.toList()
    public val closedPayments: List<ClosedPayment> = closedPayments.toList()

    override fun equals(other: Any?): Boolean =
        other is ReconciliationResult &&
            orders == other.orders &&
            strayTransfers == other.strayTransfers &&
            closedPayments == other.closedPayments

    override fun hashCode(): Int = listOf(orders, strayTransfers, closedPayments).hashCode()

    override fun toString(): String =
        "ReconciliationResult(orders=$orders, strayTransfers=$strayTransfers, closedPayments=$closedPayments)"
}
