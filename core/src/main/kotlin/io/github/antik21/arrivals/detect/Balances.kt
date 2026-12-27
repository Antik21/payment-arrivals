package io.github.antik21.arrivals.detect

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.rpc.arrayAt
import io.github.antik21.arrivals.rpc.asAddress
import io.github.antik21.arrivals.rpc.asNumber
import io.github.antik21.arrivals.rpc.asObject
import io.github.antik21.arrivals.rpc.longAt
import io.github.antik21.arrivals.rpc.malformed
import io.github.antik21.arrivals.rpc.objectAt
import io.github.antik21.arrivals.rpc.optional
import io.github.antik21.arrivals.rpc.stringAt
import kotlinx.serialization.json.JsonObject

/** One token account of a transaction before and after it. */
internal class TokenChange(
    val account: Address,
    val mint: Address,
    val decimals: Int,
    val ownerBefore: Address?,
    val owner: Address?,
    val before: ULong,
    val after: ULong,
) {
    val received: ULong get() = if (after > before) after - before else 0u
    val sent: ULong get() = if (before > after) before - after else 0u
}

private class Entry(
    val mint: Address,
    val decimals: Int,
    val owner: Address?,
    val amount: ULong,
)

// A missing array must not read as zero balances: that would count a whole balance as a payment.
private fun entries(
    meta: JsonObject,
    name: String,
): Map<Int, Entry> =
    meta.arrayAt(name).associate { element ->
        val balance = element.asObject(name)
        val amount = balance.objectAt("uiTokenAmount")
        balance.longAt("accountIndex").toInt() to
            Entry(
                mint = balance["mint"].asAddress("mint"),
                decimals =
                    amount.longAt("decimals").takeIf { it in 0..255 }?.toInt() ?: malformed("decimals"),
                owner = balance.optional("owner")?.asAddress("owner"),
                amount = amount.stringAt("amount").toULongOrNull() ?: malformed("token amount"),
            )
    }

internal fun tokenChanges(
    meta: JsonObject,
    keys: List<Address>,
): List<TokenChange> {
    val pre = entries(meta, "preTokenBalances")
    val post = entries(meta, "postTokenBalances")
    return (pre.keys + post.keys).sorted().flatMap { index ->
        val account = keys.getOrNull(index) ?: malformed("accountIndex")
        val before = pre[index]
        val after = post[index]
        if (before != null && after != null && before.mint != after.mint) {
            listOf(change(account, before, null), change(account, null, after))
        } else {
            listOf(change(account, before, after))
        }
    }
}

private fun change(
    account: Address,
    pre: Entry?,
    post: Entry?,
): TokenChange {
    val entry = post ?: pre ?: malformed("token balance")
    return TokenChange(
        account = account,
        mint = entry.mint,
        decimals = entry.decimals,
        ownerBefore = pre?.owner,
        owner = post?.owner,
        before = pre?.amount ?: 0u,
        after = post?.amount ?: 0u,
    )
}

internal fun lamports(
    meta: JsonObject,
    name: String,
    size: Int,
): List<ULong> {
    val balances = meta.arrayAt(name)
    if (balances.size != size) malformed("$name length")
    return balances.map { it.asNumber(name).content.toULongOrNull() ?: malformed(name) }
}
