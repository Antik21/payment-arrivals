package io.github.antik21.arrivals.detect

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.associatedTokenAddress

internal class Gain(
    val asset: Asset,
    val amount: TokenAmount,
    val payer: Address?,
)

internal suspend fun tokenGains(
    recipient: Address,
    changes: List<TokenChange>,
    signers: Set<Address>,
): List<Gain> =
    changes
        .filter { it.owner == recipient && it.received > 0u }
        .groupBy { it.mint }
        .flatMap { (mint, gains) ->
            val sameMint = changes.filter { it.mint == mint }
            mintGains(recipient, mint, gains, sameMint, signers)
        }

private suspend fun mintGains(
    recipient: Address,
    mint: Address,
    gains: List<TokenChange>,
    sameMint: List<TokenChange>,
    signers: Set<Address>,
): List<Gain> {
    val associated = associatedTokenAddress(recipient, mint)
    val debits = sameMint.filter { it.sent > 0u }
    val payer = payer(debits, signers)
    // Money moved between the recipient's own accounts did not arrive; take it off the paying account first.
    var ownFunds = debits.filter { it.ownerBefore == recipient }.sumSaturating { it.sent }
    return gains
        .groupBy { it.account == associated }
        .entries
        .sortedByDescending { it.key }
        .mapNotNull { (isAssociated, accounts) ->
            val gained = accounts.sumSaturating { it.received }
            val moved = minOf(ownFunds, gained)
            ownFunds -= moved
            val amount = TokenAmount(gained - moved, accounts.first().decimals)
            Gain(Asset.SplToken(mint, isAssociated), amount, payer).takeIf { gained > moved }
        }
}

// Anything less than a wallet that alone signed may be an exchange, a pool or a market maker.
private fun payer(
    debits: List<TokenChange>,
    signers: Set<Address>,
): Address? {
    val owner = debits.map { it.ownerBefore }.distinct().singleOrNull() ?: return null
    return owner.takeIf { signers == setOf(owner) && debits.all { it.owner == owner } }
}
