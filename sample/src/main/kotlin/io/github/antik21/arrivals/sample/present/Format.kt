package io.github.antik21.arrivals.sample.present

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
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
import java.util.Locale

private const val SHOWN_DECIMALS = 2

/** The phone's choice of a 12 or 24 hour day, which the language of the texts does not make. Set by the app. */
var uses24Hours: () -> Boolean = { false }

// The app has only English texts, and a date or a number in another language inside one reads as a mistake.
private val TEXT_LOCALE = Locale.ENGLISH

/**
 * A context whose plural forms and numbers in strings follow the texts, not the phone. The texts are the
 * default resources, which a bundle never splits away: nothing has to be downloaded.
 */
@SuppressLint("AppBundleLocaleChanges")
fun Context.inTextLanguage(): Context {
    // A new Configuration pins the font size to 1, so it is unset to keep following the phone.
    val override = Configuration().apply { fontScale = 0f }
    override.setLocale(TEXT_LOCALE)
    return createConfigurationContext(override)
}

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
): String {
    val formatter =
        if (uses24Hours()) {
            DateTimeFormatter.ofPattern("MMM d, y, HH:mm")
        } else {
            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        }
    return formatter.localised(zone).format(instant)
}

fun formatDay(
    instant: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).localised(zone).format(instant)

fun formatClock(
    instant: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val formatter =
        if (uses24Hours()) {
            DateTimeFormatter.ofPattern("HH:mm")
        } else {
            DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        }
    return formatter.localised(zone).format(instant)
}

private fun DateTimeFormatter.localised(zone: ZoneId) = withLocale(TEXT_LOCALE).withZone(zone)
