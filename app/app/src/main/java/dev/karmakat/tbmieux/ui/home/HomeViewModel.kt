package dev.karmakat.tbmieux.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.data.repository.ReferentielRepository
import java.time.Instant
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class HomeUiState(
    val lineCount: Int = 0,
    val stopPointCount: Int = 0,
    /** `null` : aucune mise à jour réussie à ce jour. */
    val lastUpdated: Instant? = null,
)

class HomeViewModel(repository: ReferentielRepository) : ViewModel() {

    val uiState: StateFlow<HomeUiState> = combine(
        repository.lineCount,
        repository.stopPointCount,
        repository.lastUpdated,
    ) { lines, stops, updated ->
        HomeUiState(lineCount = lines, stopPointCount = stops, lastUpdated = updated)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())
}
