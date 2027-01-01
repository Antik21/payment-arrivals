package io.github.antik21.arrivals

import com.solana.programs.TokenProgram
import com.solana.publickey.ProgramDerivedAddress
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object Programs {
    val TOKEN = Address(TokenProgram.PROGRAM_ID.base58())
    val TOKEN_2022 = Address("TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb")
    val ASSOCIATED_TOKEN = Address("ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL")
    val SYSTEM = Address("11111111111111111111111111111111")
}

/**
 * The classic Token program account that holds [mint] for [owner].
 *
 * Pure computation, but it hashes, so it runs on [dispatcher].
 */
public suspend fun associatedTokenAddress(
    owner: Address,
    mint: Address,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
): Address = withContext(dispatcher) { deriveTokenAddress(owner, mint) }

internal suspend fun deriveTokenAddress(
    owner: Address,
    mint: Address,
): Address {
    val seeds = listOf(owner, Programs.TOKEN, mint).map { it.toPublicKey().bytes }
    val derived = ProgramDerivedAddress.find(seeds, Programs.ASSOCIATED_TOKEN.toPublicKey()).getOrThrow()
    return Address(derived.base58())
}
