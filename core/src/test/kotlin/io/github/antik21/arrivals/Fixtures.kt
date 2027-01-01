package io.github.antik21.arrivals

import io.github.antik21.arrivals.rpc.RpcHttpResponse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.time.Duration
import java.time.Instant

// Addresses of real devnet wallets; references are arbitrary 32-byte values.
internal val MERCHANT = Address("FLUKaShMGJz2E3yy2kqqvQL3Sk1dWEVGRCa8fVRy93QX")
internal val PAYER = Address("Cf9abfrZbkkcKthpkKqwmA8H3LiGtGZ2ZL8NsfQzYLQP")
internal val USDC = Token.DEVNET_USDC
internal val OTHER_MINT = Address("58dvwZhUHPrBJd8yJtdkZTsDdz8XGAht7cS5k55tsbR4")

// Independently derived by the devnet ATA program, taken from real transactions.
internal val MERCHANT_ATA = Address("9k5eMQU6sGaeSBCubw6ykezVFp2stSSnUsJ7YaRPqUkA")
internal val PAYER_ATA = Address("5iv62nJJJHsV7pgJcA3sf9kp98uWaQcjyKtxFZ5dEbcW")

internal val START: Instant = Instant.ofEpochSecond(1_798_000_000)

internal fun reference(seed: Int): Address = Address.of(ByteArray(32) { (seed + it).toByte() })

internal fun usdc(text: String): TokenAmount = TokenAmount.parse(text, USDC.decimals)

internal fun order(
    id: String = "order-1",
    amount: String = "10",
    seed: Int = 1,
    recipient: Address = MERCHANT,
): PaymentOrder =
    PaymentOrder(
        id = id,
        recipient = recipient,
        token = USDC,
        amount = usdc(amount),
        reference = reference(seed),
        createdAt = START,
        expiresAt = START.plusSeconds(600),
    )

internal fun resource(name: String): String =
    requireNotNull(object {}.javaClass.getResource("/devnet/$name")) { name }.readText()

internal fun fixtureTransaction(name: String): JsonObject =
    Json
        .parseToJsonElement(resource(name))
        .jsonObject
        .getValue("result")
        .jsonObject

internal fun rateLimited(seconds: Long): RpcHttpResponse = RpcHttpResponse(429, "", Duration.ofSeconds(seconds))
