package io.github.antik21.arrivals.sample.data

import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.sample.logic.Settings

private const val ADDRESS = "receiving-address"

class PreferenceSettings(
    private val preferences: SharedPreferences,
) : Settings {
    override var receivingAddress: Address?
        get() = preferences.getString(ADDRESS, null)?.let { runCatching { Address(it) }.getOrNull() }
        set(value) = preferences.edit { putString(ADDRESS, value?.base58) }
}
