package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Programs
import io.github.antik21.arrivals.Token

internal suspend fun RpcClient.readToken(
    mint: Address,
    symbol: String,
): Token {
    val account = accountInfo(mint) ?: refuse(MintException.Reason.NoAccount, "No account at $mint")
    val owner = account.stringAt("owner")
    if (owner == Programs.TOKEN_2022.base58) {
        refuse(MintException.Reason.Token2022, "Token-2022 mints are not supported")
    }
    if (owner != Programs.TOKEN.base58) {
        refuse(MintException.Reason.NotTokenProgram, "$mint is not owned by the Token program")
    }
    val parsed = account.objectAt("data").objectAt("parsed")
    if (parsed.stringAt("type") != "mint") refuse(MintException.Reason.NotAMint, "$mint is not a mint")
    val decimals = parsed.objectAt("info").longAt("decimals").takeIf { it in 0..255 } ?: malformed("decimals")
    return Token(mint, decimals.toInt(), symbol)
}

private fun refuse(
    reason: MintException.Reason,
    message: String,
): Nothing = throw MintException(reason, message)
