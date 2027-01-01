package io.github.antik21.arrivals.sample.data

import androidx.room3.withWriteTransaction
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.sample.logic.RefundRecord
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.RefundStore
import io.github.antik21.arrivals.sample.logic.TransferKey
import io.github.antik21.arrivals.sample.logic.open
import io.github.antik21.arrivals.sample.logic.settled
import io.github.antik21.arrivals.sample.logic.signatureOrNull
import java.time.Instant

class RoomRefundStore(
    private val database: ArrivalsDatabase,
) : RefundStore {
    private val dao = database.refunds()

    override suspend fun all(): List<RefundRecord> = dao.all().map { it.toRecord() }

    override suspend fun add(record: RefundRecord) = dao.insert(record.toRow())

    override suspend fun reserve(
        record: RefundRecord,
        limit: TokenAmount,
    ): Boolean =
        database.withWriteTransaction {
            val key = record.transfer
            val earlier = dao.of(key.signature, key.recipient.base58).map { it.toRecord() }
            val settled = earlier.settled(key)
            val fits = settled <= limit.baseUnits && record.amount.baseUnits <= limit.baseUnits - settled
            val free = earlier.open(key) == null && fits
            if (free) dao.insert(record.toRow())
            free
        }

    override suspend fun markSigned(
        id: String,
        signature: String,
        signed: ByteArray?,
        verified: Boolean,
    ): Boolean = dao.markSigned(id, signature, signed, verified) == 1

    override suspend fun markUndetermined(
        id: String,
        signature: String?,
    ) = dao.markUndetermined(id, signature)

    override suspend fun markExpired(id: String) = dao.markExpired(id)

    override suspend fun land(
        id: String,
        signature: String,
    ) = dao.land(id, signature)

    override suspend fun correct(
        id: String,
        state: RefundState,
    ) = dao.correct(id, state.name)

    override suspend fun close(
        id: String,
        state: RefundState,
    ) {
        require(!state.isOpen) { "Not a final state: $state" }
        dao.close(id, state.name)
    }
}

private fun RefundRecord.toRow() =
    RefundRow(
        id = id,
        orderId = orderId,
        transferSignature = transfer.signature,
        transferRecipient = transfer.recipient.base58,
        destination = destination.base58,
        baseUnits = amount.baseUnits.toString(),
        decimals = amount.decimals,
        lastValidBlockHeight = lastValidBlockHeight,
        createdAt = createdAt.toString(),
        state = state.name,
        signature = signature,
        signed = signed,
        verified = verified,
        expired = expired,
    )

private fun RefundRow.toRecord() =
    RefundRecord(
        id = id,
        orderId = orderId,
        transfer = TransferKey(transferSignature, Address(transferRecipient)),
        destination = Address(destination),
        amount = TokenAmount(baseUnits.toULong(), decimals),
        lastValidBlockHeight = lastValidBlockHeight,
        createdAt = Instant.parse(createdAt),
        state = RefundState.valueOf(state),
        // Unreadable: as unsigned, so nothing closes by itself and the person decides.
        signature = signature?.takeIf { signatureOrNull(it) != null },
        signed = signed,
        verified = verified,
        expired = expired,
    )
