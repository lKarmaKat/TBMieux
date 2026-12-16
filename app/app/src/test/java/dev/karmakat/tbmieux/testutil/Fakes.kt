package dev.karmakat.tbmieux.testutil

import dev.karmakat.tbmieux.domain.AddFavoriteResult
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.FavoriteRepository
import dev.karmakat.tbmieux.domain.LineDirection
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.StopCatalog
import dev.karmakat.tbmieux.domain.StopGroup
import dev.karmakat.tbmieux.domain.StopPointChoice
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Dépôt de favoris en mémoire, avec la même sémantique que le DAO (positions sans trou, doublon refusé). */
class FakeFavoriteRepository : FavoriteRepository {
    private val state = MutableStateFlow<List<Favorite>>(emptyList())
    private var nextId = 1L
    val current: List<Favorite> get() = state.value
    var addError: Exception? = null
    var favoritesError: Exception? = null

    override val favorites: Flow<List<Favorite>> = state.map {
        favoritesError?.let { e -> throw e }
        it.sortedBy { f -> f.position }
    }

    override suspend fun add(newFavorite: NewFavorite): AddFavoriteResult {
        addError?.let { throw it }
        if (current.any { it.sameTriplet(newFavorite.stopPointRef, newFavorite.lineRef, newFavorite.directionRef) }) {
            return AddFavoriteResult.AlreadyPresent
        }
        val favorite = Favorite(
            id = nextId++,
            stopPointRef = newFavorite.stopPointRef,
            lineRef = newFavorite.lineRef,
            directionRef = newFavorite.directionRef,
            stopName = newFavorite.stopName,
            lineCode = newFavorite.lineCode,
            directionLabel = newFavorite.directionLabel,
            position = current.size,
            createdAt = Instant.EPOCH,
        )
        state.value = current + favorite
        return AddFavoriteResult.Added(favorite.id)
    }

    /** Simule le marquage par une mise à jour du référentiel. */
    fun setObsolete(id: Long, obsolete: Boolean = true) {
        state.value = current.map { if (it.id == id) it.copy(obsolete = obsolete) else it }
    }

    override suspend fun remove(id: Long): Favorite? {
        val removed = current.firstOrNull { it.id == id } ?: return null
        state.value = (current - removed).renumbered()
        return removed
    }

    override suspend fun restore(favorite: Favorite): AddFavoriteResult {
        if (current.any { it.id == favorite.id || it.sameTriplet(favorite.stopPointRef, favorite.lineRef, favorite.directionRef) }) {
            return AddFavoriteResult.AlreadyPresent
        }
        val list = current.toMutableList()
        list.add(favorite.position.coerceIn(0, list.size), favorite)
        state.value = list.renumbered()
        return AddFavoriteResult.Added(favorite.id)
    }

    override suspend fun reorder(orderedIds: List<Long>) {
        val byId = current.associateBy { it.id }
        val requested = orderedIds.mapNotNull { byId[it] }
        state.value = (requested + (current - requested.toSet())).renumbered()
    }

    private fun Favorite.sameTriplet(stop: String, line: String, direction: String) =
        stopPointRef == stop && lineRef == line && directionRef == direction

    private fun List<Favorite>.renumbered() = mapIndexed { index, f -> f.copy(position = index) }
}

class FakeStopCatalog(
    var groups: List<StopGroup> = emptyList(),
    var stopPoints: Map<List<String>, List<StopPointChoice>> = emptyMap(),
    var directions: Map<String, List<LineDirection>> = emptyMap(),
    empty: Boolean = false,
) : StopCatalog {
    val emptyFlow = MutableStateFlow(empty)
    override val isEmpty: Flow<Boolean> = emptyFlow
    val queries = mutableListOf<String>()
    var searchError: Exception? = null
    var directionsError: Exception? = null
    var lineSummaries: List<dev.karmakat.tbmieux.domain.LineSummary> = emptyList()
    var lineStops: Map<String, List<dev.karmakat.tbmieux.domain.LineStop>> = emptyMap()
    var linesError: Exception? = null
    var lineStopsError: Exception? = null

    override suspend fun searchStops(query: String, limit: Int): List<StopGroup> {
        queries += query
        searchError?.let { throw it }
        return groups.filter { it.normalizedName.contains(dev.karmakat.tbmieux.domain.normalizeForSearch(query)) }
    }

    override suspend fun stopPointsOf(areaRefs: List<String>): List<StopPointChoice> = stopPoints[areaRefs].orEmpty()

    override suspend fun linesWithStops(): List<dev.karmakat.tbmieux.domain.LineSummary> {
        linesError?.let { throw it }
        return lineSummaries
    }

    /** Lignes desservant la zone de chaque arrêt (grille de lignes) ; `servingError` simule une lecture en échec. */
    var servingLines: Map<String, Set<String>> = emptyMap()
    var servingError: Exception? = null

    override suspend fun linesServingStop(stopPointRef: String): Set<String> {
        servingError?.let { throw it }
        return servingLines[stopPointRef].orEmpty()
    }

    override suspend fun stopsOfLine(lineRef: String): List<dev.karmakat.tbmieux.domain.LineStop> {
        lineStopsError?.let { throw it }
        return lineStops[lineRef].orEmpty()
    }

    override suspend fun knownDirections(lineRef: String): List<LineDirection> {
        directionsError?.let { throw it }
        return directions[lineRef].orEmpty()
    }

    /** Arrêts de la carte (C1). */
    var mapStopList: List<dev.karmakat.tbmieux.domain.MapStop> = emptyList()
    var mapStopsError: Exception? = null

    /** Si posée, `mapStops` attend (chargement des arrêts « en cours »). */
    var mapStopsGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    override suspend fun mapStops(): List<dev.karmakat.tbmieux.domain.MapStop> {
        mapStopsGate?.await()
        mapStopsError?.let { throw it }
        return mapStopList
    }

    override suspend fun stopPoint(stopPointRef: String): StopPointChoice? =
        mapStopList.firstOrNull { it.stopPointRef == stopPointRef }?.let { StopPointChoice(it.stopPointRef, it.name, it.lines) }
}

/** Répertoire de lignes modifiable ; vide par défaut (toutes les lignes sont « hors référentiel »). */
class FakeLineDirectory(lines: Map<String, dev.karmakat.tbmieux.domain.LineInfo> = emptyMap()) : dev.karmakat.tbmieux.domain.LineDirectory {
    val state = MutableStateFlow(lines)
    override fun observe(): Flow<Map<String, dev.karmakat.tbmieux.domain.LineInfo>> = state
}

/** Attend (sondage) qu'une condition produite par un travail WorkManager asynchrone soit vraie ; échoue après [timeoutMs]. */
fun awaitUntil(message: String = "condition non atteinte", timeoutMs: Long = 10_000, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!condition()) {
        if (System.currentTimeMillis() > deadline) throw AssertionError("$message (délai de $timeoutMs ms dépassé)")
        Thread.sleep(20)
    }
}
