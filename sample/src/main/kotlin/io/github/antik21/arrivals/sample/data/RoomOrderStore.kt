package io.github.antik21.arrivals.sample.data

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.sample.logic.OrderStore
import java.time.Instant

class RoomOrderStore(
    database: ArrivalsDatabase,
) : OrderStore {
    private val dao = database.orders()

    override suspend fun all(): List<PaymentOrder> = dao.all().map { it.toOrder() }

    override suspend fun add(order: PaymentOrder) = dao.insert(order.toRow())
}

private fun PaymentOrder.toRow() =
    OrderRow(
        id = id,
        recipient = recipient.base58,
        mint = token.mint.base58,
        decimals = token.decimals,
        symbol = token.symbol,
        baseUnits = amount.baseUnits.toString(),
        reference = reference.base58,
        createdAt = createdAt.toString(),
        expiresAt = expiresAt.toString(),
        label = label,
        message = message,
        memo = memo,
    )

private fun OrderRow.toOrder() =
    PaymentOrder(
        id = id,
        recipient = Address(recipient),
        token = Token(Address(mint), decimals, symbol),
        amount = TokenAmount(baseUnits.toULong(), decimals),
        reference = Address(reference),
        createdAt = Instant.parse(createdAt),
        expiresAt = Instant.parse(expiresAt),
        label = label,
        message = message,
        memo = memo,
    )
