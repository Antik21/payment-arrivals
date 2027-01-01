package io.github.antik21.arrivals.detect

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.TokenAmount
import java.time.Instant

/**
 * How settled a transfer is. A [Confirmed] one can still disappear with a fork. A [Dropped] one did: no node knew it
 * after its slot was finalized. It counts as not arrived and stays stored in case that node was wrong.
 */
public enum class Confirmation { Dropped, Confirmed, Finalized }

/** What arrived. */
public sealed interface Asset {
    /** Native SOL, 9 decimals. */
    public data object Sol : Asset

    /** [associated] is true only for the recipient's derived associated token account, the one that can pay an order. */
    public class SplToken(
        public val mint: Address,
        public val associated: Boolean,
    ) : Asset {
        override fun equals(other: Any?): Boolean =
            other is SplToken && mint == other.mint && associated == other.associated

        override fun hashCode(): Int = 31 * mint.hashCode() + associated.hashCode()

        override fun toString(): String = "SplToken(mint=$mint, associated=$associated)"
    }
}

/**
 * What one transaction delivered of one asset to one recipient wallet, taken from balance changes.
 *
 * A store identifies it by [signature], [recipient] and [asset] and keeps every other field as given.
 *
 * [amount] is in the asset's own decimals. [accountKeys] lists every account of the transaction,
 * lookup tables included; order references are matched against it. [payer] is set only when the debited token
 * accounts of this mint have one owner, unchanged by the transaction, and that owner is its only signer;
 * it is null for SOL, sponsored fees and anything paid through a program, exchange or market maker.
 * A payer is not proof of who bought: a withdrawal from an exchange with one signer sets it too.
 * [blockTime] is null when the node does not tell it. [position] orders transfers inside a [slot]. [foundVia] are the addresses whose history listed it.
 */
public class ObservedTransfer(
    public val signature: Signature,
    public val recipient: Address,
    public val asset: Asset,
    public val amount: TokenAmount,
    accountKeys: Set<Address>,
    public val payer: Address?,
    public val slot: Long,
    public val position: Int,
    public val blockTime: Instant?,
    public val confirmation: Confirmation,
    foundVia: Set<Address>,
) {
    public val accountKeys: Set<Address> = accountKeys.toSet()
    public val foundVia: Set<Address> = foundVia.toSet()

    internal fun copy(
        amount: TokenAmount = this.amount,
        accountKeys: Set<Address> = this.accountKeys,
        payer: Address? = this.payer,
        slot: Long = this.slot,
        position: Int = this.position,
        blockTime: Instant? = this.blockTime,
        confirmation: Confirmation = this.confirmation,
        foundVia: Set<Address> = this.foundVia,
    ): ObservedTransfer =
        ObservedTransfer(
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

    override fun equals(other: Any?): Boolean =
        other is ObservedTransfer &&
            signature == other.signature &&
            recipient == other.recipient &&
            asset == other.asset &&
            amount == other.amount &&
            accountKeys == other.accountKeys &&
            payer == other.payer &&
            slot == other.slot &&
            position == other.position &&
            blockTime == other.blockTime &&
            confirmation == other.confirmation &&
            foundVia == other.foundVia

    override fun hashCode(): Int =
        listOf(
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
        ).hashCode()

    override fun toString(): String =
        "ObservedTransfer(signature=$signature, recipient=$recipient, asset=$asset, amount=$amount, payer=$payer, " +
            "slot=$slot, position=$position, blockTime=$blockTime, confirmation=$confirmation, " +
            "accountKeys=$accountKeys, foundVia=$foundVia)"
}
