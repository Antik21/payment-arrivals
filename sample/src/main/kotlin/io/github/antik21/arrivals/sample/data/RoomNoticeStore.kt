package io.github.antik21.arrivals.sample.data

import androidx.room3.withWriteTransaction
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.sample.logic.NoticeStore
import io.github.antik21.arrivals.sample.logic.answerOrNull
import java.time.Instant

class RoomNoticeStore(
    private val database: ArrivalsDatabase,
) : NoticeStore {
    private val dao = database.notices()

    // A row that no longer reads as a transfer is only a notice less; the app must still start.
    override suspend fun vanished(): List<ObservedTransfer> =
        dao.vanished().mapNotNull {
            answerOrNull { transfer(it.signature, it.recipient, it.mint, it.associated, it.columns) }
        }

    override suspend fun record(
        present: List<ObservedTransfer>,
        disappeared: List<ObservedTransfer>,
    ) {
        database.withWriteTransaction {
            disappeared.forEach { dao.tell(it.toRow()) }
            present.map { it.toRow() }.forEach { dao.returned(it.signature, it.recipient, it.mint, it.associated) }
        }
    }
}

private fun ObservedTransfer.toRow(): VanishedRow {
    val token = asset as? Asset.SplToken
    return VanishedRow(
        signature = signature.base58,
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
    signature = Signature(signature),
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
