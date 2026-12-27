package io.github.antik21.arrivals.sample.data

import androidx.room3.withWriteTransaction
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.sample.logic.PaymentStore
import io.github.antik21.arrivals.scan.HistoryState
import io.github.antik21.arrivals.scan.Resume
import io.github.antik21.arrivals.scan.ScanUpdate
import java.time.Instant

class RoomPaymentStore(
    private val database: ArrivalsDatabase,
) : PaymentStore {
    private val dao = database.scan()

    override suspend fun history(address: Address): HistoryState? = dao.history(address.base58)?.toState()

    override suspend fun transfers(): List<ObservedTransfer> =
        dao.transfers().map { transfer(it.signature, it.recipient, it.mint, it.associated, it.columns) }

    override suspend fun vanished(): List<ObservedTransfer> =
        dao.vanished().map { transfer(it.signature, it.recipient, it.mint, it.associated, it.columns) }

    // The notice is written with the change itself: a cancelled scan never returns its report.
    override suspend fun apply(update: ScanUpdate) {
        database.withWriteTransaction {
            val kept =
                update.saved
                    .map { it.toRow() }
                    .map { listOf(it.signature, it.recipient, it.mint) }
                    .toSet()
            update.removed.forEach {
                val row = it.toRow()
                dao.delete(row.signature, row.recipient, row.mint, row.associated)
                val replaced = listOf(row.signature, row.recipient, row.mint) in kept
                if (it.confirmation == Confirmation.Confirmed && !replaced) dao.putVanished(row.toVanished())
            }
            update.saved.forEach {
                val row = it.toRow()
                dao.put(row)
                if (it.confirmation == Confirmation.Dropped) {
                    dao.putVanished(row.toVanished())
                } else {
                    dao.deleteVanished(row.signature, row.recipient, row.mint, row.associated)
                }
            }
            update.histories.forEach { (address, state) -> dao.put(state.toRow(address)) }
        }
    }
}

private fun TransferRow.toVanished() = VanishedRow(signature, recipient, mint, associated, columns)

private fun ObservedTransfer.toRow(): TransferRow {
    val token = asset as? Asset.SplToken
    return TransferRow(
        signature = signature,
        recipient = recipient.base58,
        mint = token?.mint?.base58.orEmpty(),
        associated = token?.associated == true,
        columns =
            TransferColumns(
                amount = amount.baseUnits.toString(),
                decimals = amount.decimals,
                accountKeys = join(accountKeys),
                payer = payer?.base58,
                slot = slot,
                position = position,
                blockTime = blockTime?.toString(),
                confirmation = confirmation.name,
                foundVia = join(foundVia),
            ),
    )
}

private fun transfer(
    signature: String,
    recipient: String,
    mint: String,
    associated: Boolean,
    columns: TransferColumns,
) = ObservedTransfer(
    signature = signature,
    recipient = Address(recipient),
    asset = if (mint.isEmpty()) Asset.Sol else Asset.SplToken(Address(mint), associated),
    amount = TokenAmount(columns.amount.toULong(), columns.decimals),
    accountKeys = split(columns.accountKeys),
    payer = columns.payer?.let(::Address),
    slot = columns.slot,
    position = columns.position,
    blockTime = columns.blockTime?.let(Instant::parse),
    confirmation = Confirmation.valueOf(columns.confirmation),
    foundVia = split(columns.foundVia),
)

private fun join(addresses: Set<Address>): String = addresses.joinToString(",") { it.base58 }

private fun split(text: String): Set<Address> =
    text
        .split(',')
        .filter { it.isNotEmpty() }
        .map(::Address)
        .toSet()

private fun HistoryState.toRow(address: Address) =
    HistoryRow(
        address = address.base58,
        cursor = cursor,
        readOrder = readOrder,
        cursorSlot = cursorSlot,
        resumeBefore = resume?.before,
        resumeNewestSlot = resume?.newestSlot,
        resumeNextCursor = resume?.nextCursor,
        resumeNextCursorSlot = resume?.nextCursorSlot,
        resumeSlot = resume?.slot,
        resumeRankInSlot = resume?.rankInSlot,
    )

private fun HistoryRow.toState() =
    HistoryState(
        cursor = cursor,
        resume =
            resumeBefore?.let {
                Resume(
                    before = it,
                    newestSlot = checkNotNull(resumeNewestSlot),
                    nextCursor = resumeNextCursor,
                    nextCursorSlot = checkNotNull(resumeNextCursorSlot),
                    slot = checkNotNull(resumeSlot),
                    rankInSlot = checkNotNull(resumeRankInSlot),
                )
            },
        readOrder = readOrder,
        cursorSlot = cursorSlot,
    )
