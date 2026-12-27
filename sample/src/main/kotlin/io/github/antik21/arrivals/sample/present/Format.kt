package io.github.antik21.arrivals.sample.present

import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.sample.format.shortenKey
import io.github.antik21.arrivals.sample.model.AmountUi
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val SHOWN_DECIMALS = 2

/** Exact, with a point and no grouping, and at least two decimals where the token has them. */
fun formatAmount(amount: TokenAmount): String {
    val text = amount.toDecimalString()
    if (amount.decimals < SHOWN_DECIMALS) return text
    val shown = text.substringAfter('.', "")
    val padded = shown.padEnd(SHOWN_DECIMALS, '0')
    return text.substringBefore('.') + "." + padded
}

fun PaymentOrder.amountUi(of: TokenAmount = amount) = AmountUi(formatAmount(of), token.symbol)

/** A transfer's amount in its own unit, which need not be the order's token. */
fun ObservedTransfer.amountUi(order: PaymentOrder): AmountUi = assetAmount(asset, amount, order)

fun assetAmount(
    asset: Asset,
    amount: TokenAmount,
    order: PaymentOrder,
): AmountUi {
    val unit =
        when {
            asset == Asset.Sol -> "SOL"
            asset is Asset.SplToken && asset.mint == order.token.mint -> order.token.symbol
            else -> "of token " + shortenKey((asset as Asset.SplToken).mint.base58)
        }
    return AmountUi(formatAmount(amount), unit)
}

fun formatTime(
    instant: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): String = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(zone).format(instant)

fun formatDay(
    instant: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withZone(zone).format(instant)

fun formatClock(
    instant: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): String = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(zone).format(instant)
