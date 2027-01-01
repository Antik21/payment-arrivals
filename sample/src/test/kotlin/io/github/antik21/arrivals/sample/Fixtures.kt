package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.sample.data.ArrivalsDatabase
import io.github.antik21.arrivals.sample.data.openDatabase
import io.github.antik21.arrivals.sample.logic.Uptime
import io.github.antik21.arrivals.scan.ScanReport
import org.robolectric.RuntimeEnvironment
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

val WALLET = Address("7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU")
val PAYER = Address("9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM")
val REFERENCE = Address("Sysvar1nstructions1111111111111111111111111")
val OTHER_REFERENCE = Address("So11111111111111111111111111111111111111112")
val START: Instant = Instant.parse("2026-12-27T12:00:00Z")

class TestClock(
    var instant: Instant = START,
) : Clock(),
    Uptime {
    // Moves only with [advance]: setting [instant] is a person setting the phone's clock.
    private var up: Duration = Duration.ofHours(1)

    override fun instant() = instant

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId) = this

    override fun elapsed() = up

    fun advance(by: Duration) {
        instant += by
        up += by
    }
}

fun usdc(units: ULong) = TokenAmount(units, 6)

fun order(
    id: String = "o1",
    amount: ULong = 10_000_000u,
    reference: Address = REFERENCE,
    recipient: Address = WALLET,
) = PaymentOrder(
    id = id,
    recipient = recipient,
    token = Token.DEVNET_USDC,
    amount = usdc(amount),
    reference = reference,
    createdAt = START,
    expiresAt = START + Duration.ofMinutes(15),
)

/** A well-formed signature that reads as [name]; base58 has no 0, O, I or l. */
fun sig(name: String): Signature {
    val readable =
        name
            .replace("0", "z")
            .replace("O", "o")
            .replace("I", "i")
            .replace("l", "L")
    return Signature(readable.filter { it.isLetterOrDigit() }.padStart(88, '5'))
}

val PAY1 = sig("pay1").base58
val PAY2 = sig("pay2").base58

fun transfer(
    signature: String = PAY1,
    amount: ULong = 10_000_000u,
    confirmation: Confirmation = Confirmation.Finalized,
    reference: Address = REFERENCE,
    payer: Address? = PAYER,
    recipient: Address = WALLET,
) = ObservedTransfer(
    signature = sig(signature),
    recipient = recipient,
    asset = Asset.SplToken(Token.DEVNET_USDC.mint, associated = true),
    amount = usdc(amount),
    accountKeys = setOf(recipient, reference),
    payer = payer,
    slot = 100,
    position = 0,
    blockTime = START,
    confirmation = confirmation,
    foundVia = setOf(reference),
)

/** A file database, opened as the app opens it: closing and opening it again is what a killed process leaves. */
fun openDatabase(name: String = "test.db"): ArrivalsDatabase = openDatabase(RuntimeEnvironment.getApplication(), name)

/** A scan that read the histories of every order to the end and found [transfers]. */
fun readWhole(
    orders: List<PaymentOrder>,
    transfers: List<ObservedTransfer> = emptyList(),
) = ScanReport(transfers, orders.map { it.id }.toSet(), strayScanComplete = true)

/** What a fresh install knows before its first scan. */
val NOTHING_STORED: suspend () -> ScanReport = { ScanReport(emptyList(), emptySet()) }

fun ObservedTransfer.copy(
    signature: Signature = this.signature,
    recipient: Address = this.recipient,
    asset: Asset = this.asset,
    amount: TokenAmount = this.amount,
    accountKeys: Set<Address> = this.accountKeys,
    payer: Address? = this.payer,
    blockTime: Instant? = this.blockTime,
    confirmation: Confirmation = this.confirmation,
) = ObservedTransfer(
    signature,
    recipient,
    asset,
    amount,
    accountKeys,
    payer,
    slot,
    position,
    blockTime,
    confirmation,
    foundVia,
)

fun PaymentOrder.copy(
    message: String? = this.message,
    memo: String? = this.memo,
) = PaymentOrder(id, recipient, token, amount, reference, createdAt, expiresAt, label, message, memo)
