package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Programs
import io.github.antik21.arrivals.isOnCurve
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What an address is, as far as sending money to it goes. */
public enum class AddressKind {
    /** A person can hold its key: on the curve, and nothing there yet or a System account without data. */
    Wallet,

    /** A Token or Token-2022 account. Money sent to it as to a wallet ends up where nobody can sign for it. */
    TokenAccount,

    /** The mint of a token. */
    Mint,

    /** A program, a sysvar or another executable account. */
    Program,

    /** Anything else, including an address off the curve with nothing there, as a token account not yet created. */
    Other,
}

/**
 * Tells what is at [address], to judge an address before money is sent to it. Only [AddressKind.Wallet] is safe as
 * a receiving address, and even that only says what exists now: it cannot prove that somebody holds the key.
 *
 * What [offlineAddressKind] can answer takes no request. Call it from a background dispatcher.
 *
 * @throws RpcException when the node cannot say or serves another cluster.
 */
public suspend fun RpcClient.addressKind(address: Address): AddressKind {
    offlineAddressKind(address)?.let { return it }
    verifyCluster()
    val account = accountInfo(address)
    return when {
        account == null -> walletIfOnCurve(address)
        account.booleanAt("executable") -> AddressKind.Program
        account.ownedByTokenProgram() -> tokenKind(account)
        account.stringAt("owner") != Programs.SYSTEM.base58 || account.hasData() -> AddressKind.Other
        else -> walletIfOnCurve(address)
    }
}

/**
 * The part of [addressKind] that needs no node: [AddressKind.Program] for known programs and sysvars,
 * [AddressKind.Other] for the incinerator, and null when only the node can say. Null is not an approval, on or off
 * the curve. Pure computation.
 */
public fun offlineAddressKind(address: Address): AddressKind? =
    when (address) {
        in knownPrograms -> AddressKind.Program
        INCINERATOR -> AddressKind.Other
        else -> null
    }

private fun walletIfOnCurve(address: Address): AddressKind =
    if (address.isOnCurve()) AddressKind.Wallet else AddressKind.Other

private fun tokenKind(account: JsonObject): AddressKind {
    val parsed = (account["data"] as? JsonObject)?.objectAt("parsed") ?: return AddressKind.Other
    return when (parsed.stringAt("type")) {
        "account" -> AddressKind.TokenAccount
        "mint" -> AddressKind.Mint
        else -> AddressKind.Other
    }
}

internal fun JsonObject.ownedByTokenProgram(): Boolean {
    val owner = stringAt("owner")
    return owner == Programs.TOKEN.base58 || owner == Programs.TOKEN_2022.base58
}

// Unparsed data is `["<base64>", "base64"]`; anything else means there is something in it.
internal fun JsonObject.hasData(): Boolean =
    ((this["data"] as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.content != ""

internal val INCINERATOR = Address("1nc1nerator11111111111111111111111111111111")

internal val knownPrograms: Set<Address> =
    setOf(Programs.SYSTEM, Programs.TOKEN, Programs.TOKEN_2022, Programs.ASSOCIATED_TOKEN) +
        listOf(
            "MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr",
            "Memo1UhkJRfHyvLMcVucJwxXeuD728EqVDDwQDxFMNo",
            "ComputeBudget111111111111111111111111111111",
            "Stake11111111111111111111111111111111111111",
            "Vote111111111111111111111111111111111111111",
            "Config1111111111111111111111111111111111111",
            "AddressLookupTab1e1111111111111111111111111",
            "BPFLoader1111111111111111111111111111111111",
            "BPFLoader2111111111111111111111111111111111",
            "BPFLoaderUpgradeab1e11111111111111111111111",
            "NativeLoader1111111111111111111111111111111",
            "Ed25519SigVerify111111111111111111111111111",
            "KeccakSecp256k11111111111111111111111111111",
            "Secp256r1SigVerify1111111111111111111111111",
            "SysvarC1ock11111111111111111111111111111111",
            "SysvarEpochRewards1111111111111111111111111",
            "SysvarEpochSchedu1e111111111111111111111111",
            "SysvarFees111111111111111111111111111111111",
            "Sysvar1nstructions1111111111111111111111111",
            "SysvarLastRestartS1ot1111111111111111111111",
            "SysvarRecentB1ockHashes11111111111111111111",
            "SysvarRent111111111111111111111111111111111",
            "SysvarRewards111111111111111111111111111111",
            "SysvarS1otHashes111111111111111111111111111",
            "SysvarS1otHistory11111111111111111111111111",
            "SysvarStakeHistory1111111111111111111111111",
        ).map(::Address)
