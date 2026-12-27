package io.github.antik21.arrivals.sample.screen

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.sample.logic.ConnectResult
import io.github.antik21.arrivals.sample.logic.Settings
import io.github.antik21.arrivals.sample.logic.Wallet
import io.github.antik21.arrivals.sample.logic.WalletProblem
import io.github.antik21.arrivals.sample.model.AddressError
import io.github.antik21.arrivals.sample.model.SetupUi
import io.github.antik21.arrivals.sample.model.WalletError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TYPED = "typed"
private const val PENDING = "pending"

class SetupViewModel(
    private val saved: SavedStateHandle,
    private val settings: Settings,
    private val wallet: Wallet,
) : ViewModel() {
    private val current =
        MutableStateFlow(
            SetupUi(
                typedAddress = saved[TYPED] ?: "",
                savedAddress = settings.receivingAddress?.base58,
                pendingAddress = saved[PENDING],
            ),
        )
    val state: StateFlow<SetupUi> = current

    private val finished = MutableStateFlow(false)

    /** True once an address was stored; the screen leaves and calls [left]. */
    val done: StateFlow<Boolean> = finished

    fun type(text: String) {
        saved[TYPED] = text
        current.update { it.copy(typedAddress = text, addressError = null) }
    }

    fun useTyped() {
        val address = runCatching { Address(current.value.typedAddress.trim()) }.getOrNull()
        if (address == null) {
            current.update { it.copy(addressError = AddressError.Invalid) }
        } else {
            propose(address)
        }
    }

    fun connect() {
        if (current.value.connecting) return
        current.update { it.copy(connecting = true, walletError = null) }
        viewModelScope.launch {
            val result = wallet.connect()
            current.update { it.copy(connecting = false) }
            when (result) {
                is ConnectResult.Connected -> propose(result.address)
                is ConnectResult.Problem -> current.update { it.copy(walletError = result.problem.walletError()) }
            }
        }
    }

    fun left() {
        finished.value = false
    }

    fun accept() {
        val address = current.value.pendingAddress ?: return
        settings.receivingAddress = Address(address)
        wallet.addressChosen(Address(address))
        saved[PENDING] = null
        current.update { it.copy(savedAddress = address, pendingAddress = null) }
        finished.value = true
    }

    fun cancel() {
        saved[PENDING] = null
        current.update { it.copy(pendingAddress = null) }
    }

    private fun propose(address: Address) {
        saved[PENDING] = address.base58
        current.update { it.copy(pendingAddress = address.base58, addressError = null, walletError = null) }
    }
}

private fun WalletProblem.walletError(): WalletError =
    when (this) {
        WalletProblem.NoWallet -> WalletError.NoWallet
        WalletProblem.Refused -> WalletError.Refused
        WalletProblem.Timeout -> WalletError.Timeout
        WalletProblem.WrongAccount, WalletProblem.Failed -> WalletError.Failed
    }
