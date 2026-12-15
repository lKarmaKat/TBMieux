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

/**
 * Un message (une carte) et les lignes qu'il concerne. [alert] est l'une des lignes du message (texte identique pour toutes).
 *
 * @property lineCodes codes des lignes concernées : lignes des favoris d'abord, puis tri naturel ; en mode favoris, seulement les favorites.
 */
data class MessageAlerts(
    val alert: Alert,
    val lineCodes: List<String>,
    val hasFavoriteLine: Boolean,
)

/** Un message est « multi-lignes » à partir de ce nombre de lignes (mode réseau). */
const val MULTI_LINE_THRESHOLD = 4

data class AlertsUiState(
    /** `false` tant que la première lecture du cache n'est pas terminée. */
    val loaded: Boolean = false,
    /** Interrupteur « Toutes les lignes du réseau » ; faux : lignes des favoris seulement. */
    val showAllLines: Boolean = false,
    val hasFavorites: Boolean = false,
    /**
     * Cartes par message : en mode favoris, tous les messages touchant un favori ; en mode réseau, seulement ceux qui
     * concernent au moins [MULTI_LINE_THRESHOLD] lignes (section « Messages concernant plusieurs lignes »).
     */
    val messages: List<MessageAlerts> = emptyList(),
    /** Mode réseau : groupes par ligne des autres messages, lignes des favoris d'abord puis tri naturel. Vide en mode favoris. */
    val groups: List<LineAlerts> = emptyList(),
    /** Âge de la dernière récupération réussie ; `null` : aucune à ce jour (jamais chargé). */
    val age: DataAge? = null,
    val refreshing: Boolean = false,
    /** Dernière actualisation en échec (cache conservé) ; `null` après un succès ou un « rien à faire ». */
    val problem: RefreshFailure? = null,
    /** Instant du calcul (horloge injectée) : année de référence des dates de fin de validité. */
    val now: Instant = Instant.EPOCH,
) {
    /** Rien n'a jamais été chargé et la récupération échoue : « Données indisponibles » avec « Réessayer » (≠ « aucune perturbation »). */
    val unavailable: Boolean get() = age == null && problem != null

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
        val lineOrder = Comparator<String> { a, b ->
            val fa = a in favoriteLines
            val fb = b in favoriteLines
            when {
                fa != fb -> if (fa) -1 else 1
                else -> LineCodeComparator.compare(board.lines.codeOf(a), board.lines.codeOf(b)).takeIf { it != 0 } ?: a.compareTo(b)
            }
        }
        val byMessage = visible.groupBy { it.id }.values.map { rows ->
            val refs = rows.map { it.lineRef }.distinct().sortedWith(lineOrder)
            val first = rows.first { it.lineRef == refs.first() }
            Triple(first, refs, refs.any { it in favoriteLines })
        }
        fun card(entry: Triple<Alert, List<String>, Boolean>) =
            MessageAlerts(entry.first, entry.second.map { board.lines.codeOf(it) }, entry.third)
        val cardOrder = Comparator<Triple<Alert, List<String>, Boolean>> { a, b ->
            when {
                a.third != b.third -> if (a.third) -1 else 1
                else -> order.compare(a.first, b.first)
            }
        }
        val messages: List<MessageAlerts>
        val groups: List<LineAlerts>
        if (!all) {
            messages = byMessage.sortedWith(cardOrder).map(::card)
            groups = emptyList()
        } else {
            val (multi, single) = byMessage.partition { it.second.size >= MULTI_LINE_THRESHOLD }
            messages = multi.sortedWith(cardOrder).map(::card)
            val singleIds = single.map { it.first.id }.toSet()
            groups = visible.filter { it.id in singleIds }.groupBy { it.lineRef }.map { (lineRef, alerts) ->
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
        }
        AlertsUiState(
            loaded = true,
            showAllLines = all,
            hasFavorites = board.favorites.isNotEmpty(),
            messages = messages,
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
