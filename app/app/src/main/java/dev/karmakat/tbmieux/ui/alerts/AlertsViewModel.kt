package dev.karmakat.tbmieux.ui.alerts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.AlertCache
import dev.karmakat.tbmieux.domain.AlertCacheState
import dev.karmakat.tbmieux.domain.AlertRefreshResult
import dev.karmakat.tbmieux.domain.DataAge
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.FavoriteRepository
import dev.karmakat.tbmieux.domain.LineCodeComparator
import dev.karmakat.tbmieux.domain.LineDirectory
import dev.karmakat.tbmieux.domain.LineInfo
import dev.karmakat.tbmieux.domain.RefreshAlerts
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.active
import dev.karmakat.tbmieux.domain.alertComparator
import dev.karmakat.tbmieux.domain.codeOf
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Messages actifs d'une ligne. [known] : la ligne est dans le référentiel ; sinon [code] est déduit de son identifiant. */
data class LineAlerts(
    val lineRef: String,
    val code: String,
    val name: String?,
    val known: Boolean,
    val isFavoriteLine: Boolean,
    /** Perturbations d'abord, puis informations, puis identifiant. */
    val alerts: List<Alert>,
)

data class AlertsUiState(
    /** `false` tant que la première lecture du cache n'est pas terminée. */
    val loaded: Boolean = false,
    /** Interrupteur « Toutes les lignes du réseau » ; faux : lignes des favoris seulement. */
    val showAllLines: Boolean = false,
    val hasFavorites: Boolean = false,
    /** Groupes par ligne : d'abord les lignes des favoris, puis les autres ; chacun en tri naturel des codes. */
    val groups: List<LineAlerts> = emptyList(),
    /** Âge de la dernière récupération réussie ; `null` : aucune à ce jour (jamais chargé). */
    val age: DataAge? = null,
    val refreshing: Boolean = false,
    /** Dernière actualisation en échec (cache conservé) ; `null` après un succès ou un « rien à faire ». */
    val problem: RefreshFailure? = null,
    /** Instant du calcul (horloge injectée) : année de référence des dates de fin de validité. */
    val now: Instant = Instant.EPOCH,
) {
    /** Données anciennes : plus de 15 min depuis la dernière récupération (même seuil que les passages). */
    val stale: Boolean get() = age?.dimmed == true
}

/**
 * Écran E4 « Perturbations » : messages actifs groupés par ligne, lignes des favoris d'abord, interrupteur pour tout le réseau.
 *
 * @param tickInterval période de recalcul des messages actifs (une fin de validité passe sans requête réseau).
 */
class AlertsViewModel(
    private val favorites: FavoriteRepository,
    private val alertCache: AlertCache,
    private val lineDirectory: LineDirectory,
    private val refreshAlerts: RefreshAlerts,
    private val clock: Clock,
    private val tickInterval: Duration = Duration.ofSeconds(30),
) : ViewModel() {

    /** [problem] : dernier échec et son instant ; il n'est affiché que tant qu'aucune récupération plus récente n'a réussi. */
    private data class RefreshState(val refreshing: Boolean = false, val problem: RefreshFailure? = null, val failedAt: Instant? = null)

    private val refreshState = MutableStateFlow(RefreshState())
    private val showAll = MutableStateFlow(false)

    private val ticker: Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(tickInterval.toMillis())
        }
    }

    private class Board(
        val favorites: List<Favorite>,
        val cache: AlertCacheState,
        val lines: Map<String, LineInfo>,
    )

    private val board: Flow<Board> = combine(favorites.favorites, alertCache.observe(), lineDirectory.observe(), ticker) { list, cache, lines, _ ->
        Board(list, cache, lines)
    }

    val uiState: StateFlow<AlertsUiState> = combine(board, showAll, refreshState) { board, all, refresh ->
        val now = clock.instant()
        val favoriteLines = board.favorites.map { it.lineRef }.toSet()
        val active = board.cache.alerts.active(now)
        val visible = if (all) active else active.filter { it.lineRef in favoriteLines }
        val order = alertComparator { board.lines.codeOf(it) }
        val groups = visible.groupBy { it.lineRef }.map { (lineRef, alerts) ->
            LineAlerts(
                lineRef = lineRef,
                code = board.lines.codeOf(lineRef),
                name = board.lines[lineRef]?.name,
                known = lineRef in board.lines,
                isFavoriteLine = lineRef in favoriteLines,
                alerts = alerts.sortedWith(order),
            )
        }.sortedWith(
            compareBy<LineAlerts> { !it.isFavoriteLine }
                .thenComparator { a, b -> LineCodeComparator.compare(a.code, b.code) }
                .thenBy { it.lineRef },
        )
        AlertsUiState(
            loaded = true,
            showAllLines = all,
            hasFavorites = board.favorites.isNotEmpty(),
            groups = groups,
            age = board.cache.fetchedAt?.let { DataAge.of(it, now) },
            refreshing = refresh.refreshing,
            now = now,
            problem = refresh.problem?.takeIf {
                // Une récupération réussie plus récente que l'échec (autre écran, appel concurrent) l'efface.
                val fetchedAt = board.cache.fetchedAt
                fetchedAt == null || refresh.failedAt == null || fetchedAt <= refresh.failedAt
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AlertsUiState())

    fun setShowAllLines(value: Boolean) {
        showAll.value = value
    }

    /** Ouverture de l'écran : actualisation limitée par le plafond de 5 min de [RefreshAlerts]. */
    fun onScreenStarted() = refresh(force = false)

    /** Tirer pour rafraîchir : sans plafond, sauf si une actualisation est déjà en cours. */
    fun refresh() = refresh(force = true)

    private fun refresh(force: Boolean) {
        if (refreshState.value.refreshing) return
        refreshState.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            val result = try {
                refreshAlerts(force = force)
            } catch (e: CancellationException) {
                refreshState.update { it.copy(refreshing = false) }
                throw e
            } catch (e: Exception) {
                AlertRefreshResult.Failed(RefreshFailure.Storage)
            }
            refreshState.update { current ->
                when (result) {
                    is AlertRefreshResult.Failed -> RefreshState(false, result.failure, clock.instant())
                    is AlertRefreshResult.Refreshed -> RefreshState(false)
                    // Rien demandé (plafond, appel concurrent) : un échec précédent reste signalé jusqu'à une vraie récupération.
                    AlertRefreshResult.Skipped -> current.copy(refreshing = false)
                }
            }
        }
    }
}
