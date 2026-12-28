package io.github.antik21.arrivals.reconcile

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
    public data class PartiallyPaid(
        val received: TokenAmount,
        val missing: TokenAmount,
    ) : OrderStatus

    /** The amount is covered or exceeded. [confirmation] is Finalized once finalized transfers alone cover it. */
    public data class Paid(
        val confirmation: Confirmation,
    ) : OrderStatus

    /** The order's history was not read completely and what was read does not cover it. Not the same as unpaid. */
    public data object Unknown : OrderStatus
}

/** Something a person should look at. Signatures identify the transaction concerned. */
public sealed interface Issue {
    /** The transfer that covered the order brought [excess] too much: refund the difference. */
    public data class Overpaid(
        val signature: String,
        val excess: TokenAmount,
    ) : Issue

    /** A further transfer after the order was covered: refund it. */
    public data class DuplicatePayment(
        val signature: String,
        val amount: TokenAmount,
    ) : Issue

    /**
     * Block time after expiry. It still counts; the receiver accepts or refunds.
     *
     * This compares the chain's clock with [io.github.antik21.arrivals.PaymentOrder.expiresAt], which came from the
     * device's clock: a device running behind makes a payment in time look late (see `RpcClient.clusterTime`).
     */
    public data class LatePayment(
        val signature: String,
    ) : Issue

    /** Arrived under this reference but cannot pay the order: refund by hand. */
    public data class WrongAsset(
        val signature: String,
        val asset: Asset,
        val amount: TokenAmount,
    ) : Issue

    /** One transaction names several orders and is credited to none: review by hand. */
    public data class Ambiguous(
        val signature: String,
    ) : Issue
}

/** [transfers] are every transfer under the order's reference, oldest first, ambiguous ones included. */
public data class OrderResult(
    val status: OrderStatus,
    val issues: List<Issue>,
    val transfers: List<ObservedTransfer>,
)

/**
 * A transfer no order can claim: it names no known reference, or one of an order with another wallet.
 * [candidateOrders] miss exactly this amount; nothing is attached to them.
 */
public data class StrayTransfer(
    val transfer: ObservedTransfer,
    val candidateOrders: List<String>,
)

/** [orders] is keyed by order id. */
public data class ReconciliationResult(
    val orders: Map<String, OrderResult>,
    val strayTransfers: List<StrayTransfer>,
)
