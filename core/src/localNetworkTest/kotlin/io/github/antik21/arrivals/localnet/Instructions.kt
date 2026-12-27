package io.github.antik21.arrivals.localnet

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Programs
import io.github.antik21.arrivals.associatedTokenAddress

internal val MEMO = Address("MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr")
private val COMPUTE_BUDGET = Address("ComputeBudget111111111111111111111111111111")

internal object Ix {
    fun createMint(
        payer: Address,
        mint: Address,
        authority: Address,
        rent: Long,
        decimals: Int,
    ): List<Instruction> {
        val size = 82L
        val create = u32(0) + u64(rent) + u64(size) + Programs.TOKEN.bytes()
        val initialize = byteArrayOf(20, decimals.toByte()) + authority.bytes() + byteArrayOf(0)
        val accounts = listOf(Meta(payer, signer = true, writable = true), Meta(mint, signer = true, writable = true))
        return listOf(
            Instruction(Programs.SYSTEM, accounts, create),
            Instruction(Programs.TOKEN, listOf(Meta(mint, writable = true)), initialize),
        )
    }

    /** Creates the associated token account unless it exists. [owner] may be any address. */
    suspend fun createTokenAccount(
        payer: Address,
        owner: Address,
        mint: Address,
    ): Instruction =
        Instruction(
            Programs.ASSOCIATED_TOKEN,
            listOf(
                Meta(payer, signer = true, writable = true),
                Meta(associatedTokenAddress(owner, mint), writable = true),
                Meta(owner),
                Meta(mint),
                Meta(Programs.SYSTEM),
                Meta(Programs.TOKEN),
            ),
            byteArrayOf(1),
        )

    /** A token account of [owner] at its own address, which is not the associated one. */
    fun createPlainTokenAccount(
        payer: Address,
        account: Address,
        owner: Address,
        mint: Address,
        rent: Long,
    ): List<Instruction> {
        val create = u32(0) + u64(rent) + u64(165) + Programs.TOKEN.bytes()
        val accounts =
            listOf(Meta(payer, signer = true, writable = true), Meta(account, signer = true, writable = true))
        val initialize = byteArrayOf(18) + owner.bytes()
        return listOf(
            Instruction(Programs.SYSTEM, accounts, create),
            Instruction(Programs.TOKEN, listOf(Meta(account, writable = true), Meta(mint)), initialize),
        )
    }

    fun mintTo(
        mint: Address,
        account: Address,
        authority: Address,
        units: Long,
    ): Instruction =
        Instruction(
            Programs.TOKEN,
            listOf(Meta(mint, writable = true), Meta(account, writable = true), Meta(authority, signer = true)),
            byteArrayOf(7) + u64(units),
        )

    suspend fun transfer(
        from: Address,
        to: Address,
        mint: Address,
        units: Long,
        decimals: Int,
        references: List<Address> = emptyList(),
    ): Instruction =
        Instruction(
            Programs.TOKEN,
            listOf(
                Meta(associatedTokenAddress(from, mint), writable = true),
                Meta(mint),
                Meta(associatedTokenAddress(to, mint), writable = true),
                Meta(from, signer = true),
            ) + references.map { Meta(it) },
            byteArrayOf(12) + u64(units) + byteArrayOf(decimals.toByte()),
        )

    fun solTransfer(
        from: Address,
        to: Address,
        lamports: Long,
        references: List<Address>,
    ): Instruction =
        Instruction(
            Programs.SYSTEM,
            listOf(Meta(from, signer = true, writable = true), Meta(to, writable = true)) + references.map { Meta(it) },
            u32(2) + u64(lamports),
        )

    fun memo(text: String): Instruction = Instruction(MEMO, emptyList(), text.encodeToByteArray())

    fun computeBudget(): List<Instruction> =
        listOf(
            Instruction(COMPUTE_BUDGET, emptyList(), byteArrayOf(2) + u32(200_000)),
            Instruction(COMPUTE_BUDGET, emptyList(), byteArrayOf(3) + u64(1_000)),
        )

    /**
     * The associated token program moves the tokens of an account owned by [wallet]'s own token account to
     * [wallet]: the only bundled way to get a token transfer as an inner instruction.
     */
    suspend fun recoverNested(
        wallet: Address,
        ownerMint: Address,
        nestedMint: Address,
    ): Instruction {
        val owner = associatedTokenAddress(wallet, ownerMint)
        return Instruction(
            Programs.ASSOCIATED_TOKEN,
            listOf(
                Meta(associatedTokenAddress(owner, nestedMint), writable = true),
                Meta(nestedMint),
                Meta(associatedTokenAddress(wallet, nestedMint), writable = true),
                Meta(owner),
                Meta(ownerMint),
                Meta(wallet, signer = true, writable = true),
                Meta(Programs.TOKEN),
            ),
            byteArrayOf(2),
        )
    }
}
