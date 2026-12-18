package dev.karmakat.tbmieux.testutil

import dev.karmakat.tbmieux.ui.settings.LiveRefreshPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** Préférence d'actualisation à l'écran en mémoire (30 s par défaut, comme la valeur absente en production). */
class FakeLiveRefreshPreferences(initial: Int = 30) : LiveRefreshPreferences {
    private val state = MutableStateFlow(initial)
    override val seconds: Flow<Int> = state
    val current: Int get() = state.value

    override suspend fun setSeconds(seconds: Int) {
        state.value = seconds
    }
}
