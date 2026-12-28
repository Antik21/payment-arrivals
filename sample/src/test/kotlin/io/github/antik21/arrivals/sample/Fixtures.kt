package io.github.antik21.arrivals.sample

import androidx.room3.Room
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.TimeSource
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.sample.data.ArrivalsDatabase
import io.github.antik21.arrivals.sample.logic.Uptime
import org.robolectric.RuntimeEnvironment
import java.time.Duration
import java.time.Instant

val WALLET = Address("7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU")
val PAYER = Address("9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM")
val REFERENCE = Address("Sysvar1nstructions1111111111111111111111111")
val OTHER_REFERENCE = Address("So11111111111111111111111111111111111111112")
val START: Instant = Instant.parse("2026-12-27T12:00:00Z")

class TestClock(
    var instant: Instant = START,
) : TimeSource,
    Uptime {
    // Moves only with [advance]: setting [instant] is a person setting the phone's clock.
    private var up: Duration = Duration.ofHours(1)

    override fun now() = instant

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

fun transfer(
    signature: String = "pay1",
    amount: ULong = 10_000_000u,
    confirmation: Confirmation = Confirmation.Finalized,
    reference: Address = REFERENCE,
    payer: Address? = PAYER,
    recipient: Address = WALLET,
) = ObservedTransfer(
    signature = signature,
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

/** A file database, so that closing and opening it again is what a killed process leaves. */
fun openDatabase(name: String = "test.db"): ArrivalsDatabase =
    Room
        .databaseBuilder(RuntimeEnvironment.getApplication(), ArrivalsDatabase::class.java, name)
        .build()
