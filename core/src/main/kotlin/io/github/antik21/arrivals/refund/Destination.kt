package io.github.antik21.arrivals.refund

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Programs
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.isOnCurve
import io.github.antik21.arrivals.refund.RefundException.Reason
import io.github.antik21.arrivals.rpc.INCINERATOR
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.accountInfo
import io.github.antik21.arrivals.rpc.booleanAt
import io.github.antik21.arrivals.rpc.hasData
import io.github.antik21.arrivals.rpc.knownPrograms
import io.github.antik21.arrivals.rpc.ownedByTokenProgram
import io.github.antik21.arrivals.rpc.stringAt

/** The wallet to refund, as far as it can be judged without the node. Money sent to anything else is lost. */
internal fun refundDestination(
    order: PaymentOrder,
    transfer: ObservedTransfer,
    given: Address?,
): Address {
    val owner =
        given ?: transfer.payer?.takeIf { order.reference in transfer.accountKeys }
            ?: refuse(Reason.PayerUnknown, "The payer cannot be determined: ask for a wallet")
    when {
        owner == order.recipient -> {
            refuse(Reason.SenderItself, "This is the sending wallet itself")
        }

        owner == order.token.mint -> {
            refuse(Reason.TokenMint, "This is the token's mint, not a wallet")
        }

        owner == order.reference -> {
            refuse(Reason.OrderReference, "This is the order's reference, not a wallet")
        }

        owner in knownPrograms || owner == INCINERATOR -> {
            refuse(
                Reason.KnownProgram,
                "This is a program or system address, not a wallet",
            )
        }

        !owner.isOnCurve() -> {
            refuse(Reason.OffCurve, "This is a program or token account address, not a wallet")
        }
    }
    return owner
}

/** An address nothing was created at yet, or a plain System account. Throws if the node cannot say. */
internal suspend fun RpcClient.requireWallet(address: Address) {
    val account = accountInfo(address) ?: return
    when {
        account.ownedByTokenProgram() -> {
            refuse(Reason.TokenAccount, "This is a token account or a mint: ask for the address of the wallet itself")
        }

        account.booleanAt("executable") || account.stringAt("owner") != Programs.SYSTEM.base58 -> {
            refuse(Reason.ProgramAccount, "This account belongs to a program, not to a person's wallet")
        }

        account.hasData() -> {
            refuse(Reason.AccountWithData, "This account holds data, so it is not an ordinary wallet")
        }
    }
}

private fun refuse(
    reason: Reason,
    message: String,
): Nothing = throw RefundException.AddressRequired(reason, message)
