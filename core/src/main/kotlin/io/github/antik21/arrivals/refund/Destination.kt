package io.github.antik21.arrivals.refund

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Programs
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.isOnCurve
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.booleanAt
import io.github.antik21.arrivals.rpc.stringAt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The wallet to refund, as far as it can be judged without the node. Money sent to anything else is lost. */
internal fun refundDestination(
    order: PaymentOrder,
    transfer: ObservedTransfer,
    given: Address?,
): Address {
    val owner =
        given ?: transfer.payer?.takeIf { order.reference in transfer.accountKeys }
            ?: refuse("The payer cannot be determined: ask for a wallet")
    when {
        owner == order.recipient -> refuse("This is the sending wallet itself")
        owner == order.token.mint -> refuse("This is the token's mint, not a wallet")
        owner == order.reference -> refuse("This is the order's reference, not a wallet")
        owner in programs -> refuse("This is a program or system address, not a wallet")
        !owner.isOnCurve() -> refuse("This is a program or token account address, not a wallet")
    }
    return owner
}

/** An address nothing was created at yet, or a plain System account. Throws if the node cannot say. */
internal suspend fun RpcClient.requireWallet(address: Address) {
    val account = accountInfo(address) ?: return
    val owner = account.stringAt("owner")
    when {
        owner == Programs.TOKEN.base58 || owner == Programs.TOKEN_2022.base58 -> {
            refuse("This is a token account or a mint: ask for the address of the wallet itself")
        }

        account.booleanAt("executable") || owner != Programs.SYSTEM.base58 -> {
            refuse("This account belongs to a program, not to a person's wallet")
        }

        account.hasData() -> {
            refuse("This account holds data, so it is not an ordinary wallet")
        }
    }
}

// Unparsed data is `["<base64>", "base64"]`; anything else means there is something in it.
private fun JsonObject.hasData(): Boolean =
    ((this["data"] as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.content != ""

private fun refuse(reason: String): Nothing = throw RefundException.AddressRequired(reason)

private val programs: Set<Address> =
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
            "1nc1nerator11111111111111111111111111111111",
        ).map(::Address)
