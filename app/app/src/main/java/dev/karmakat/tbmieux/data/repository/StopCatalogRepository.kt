package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.data.db.ReferentielDao
import dev.karmakat.tbmieux.domain.LineDirection
import dev.karmakat.tbmieux.domain.LineStop
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.domain.MapStop
import dev.karmakat.tbmieux.domain.StopArea
import dev.karmakat.tbmieux.domain.StopCatalog
import dev.karmakat.tbmieux.domain.StopGroup
import dev.karmakat.tbmieux.domain.StopPointChoice
import dev.karmakat.tbmieux.domain.groupStopAreas
import dev.karmakat.tbmieux.domain.normalizeForSearch
import dev.karmakat.tbmieux.domain.sortedNaturally
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

/** Recherche d'arrêts sur les référentiels Room. */
class StopCatalogRepository(
    private val dao: ReferentielDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : StopCatalog {

    override val isEmpty: Flow<Boolean> =
        combine(dao.observeLineCount(), dao.observeStopPointCount()) { lines, stops -> lines == 0 || stops == 0 }
            .distinctUntilChanged()

    override suspend fun searchStops(query: String, limit: Int): List<StopGroup> = withContext(ioDispatcher) {
        // Marge : plusieurs zones homonymes se regroupent en une seule entrée.
        val areas = dao.searchAreas(query, limit = limit * AREA_OVERFETCH)
        if (areas.isEmpty()) return@withContext emptyList()
        val linesByArea = dao.linesOfAreas(areas.map { it.areaRef })
            .groupBy({ it.areaRef }, { LineSummary(it.lineRef, it.code) })
        groupStopAreas(areas.map { StopArea(it.areaRef, it.name) }, linesByArea).take(limit)
    }

    override suspend fun stopPointsOf(areaRefs: List<String>): List<StopPointChoice> = withContext(ioDispatcher) {
        val codes = dao.allLines().associate { it.lineRef to it.code }
        dao.stopPointsOfAreas(areaRefs).mapNotNull { sp ->
            val lines = sp.lineLinks.map { it.lineRef }.distinct().map { LineSummary(it, codes[it] ?: it) }.sortedNaturally()
            // Un arrêt physique sans ligne n'est pas proposé.
            if (lines.isEmpty()) null else StopPointChoice(sp.stopPoint.stopPointRef, sp.stopPoint.name, lines)
        }
    }

    override suspend fun linesWithStops(): List<LineSummary> = withContext(ioDispatcher) {
        dao.linesWithStops().map { LineSummary(it.lineRef, it.code, it.name) }.sortedNaturally()
    }

    override suspend fun linesServingStop(stopPointRef: String): Set<String> = withContext(ioDispatcher) {
        val sp = dao.getStopPoint(stopPointRef) ?: return@withContext emptySet()
        val areaRef = sp.stopPoint.areaRef
        if (areaRef != null) dao.linesOfArea(areaRef).map { it.lineRef }.toSet() else sp.lineLinks.map { it.lineRef }.toSet()
    }

    override suspend fun stopsOfLine(lineRef: String): List<LineStop> = withContext(ioDispatcher) {
        dao.stopsOfLine(lineRef)
            .map { LineStop(it.stopPointRef, it.name) }
            // Tri alphabétique insensible aux accents et à la casse (SQLite trie par code de caractère).
            .sortedWith(compareBy<LineStop> { normalizeForSearch(it.name) }.thenBy { it.name }.thenBy { it.stopPointRef })
    }

    override suspend fun knownDirections(lineRef: String): List<LineDirection> = withContext(ioDispatcher) {
        dao.directionsOfLine(lineRef).map { LineDirection(it.lineRef, it.directionRef, it.label) }
    }

    override suspend fun mapStops(): List<MapStop> = withContext(ioDispatcher) {
        val codes = dao.allLines().associate { it.lineRef to it.code }
        dao.servedStopPoints().map { sp ->
            MapStop(
                stopPointRef = sp.stopPoint.stopPointRef,
                areaRef = sp.stopPoint.areaRef,
                name = sp.stopPoint.name,
                latitude = sp.stopPoint.latitude,
                longitude = sp.stopPoint.longitude,
                lines = sp.lineLinks.map { it.lineRef }.distinct().map { LineSummary(it, codes[it] ?: it) }.sortedNaturally(),
            )
        }
    }

    override suspend fun stopPoint(stopPointRef: String): StopPointChoice? = withContext(ioDispatcher) {
        val sp = dao.getStopPoint(stopPointRef) ?: return@withContext null
        val codes = dao.allLines().associate { it.lineRef to it.code }
        val lines = sp.lineLinks.map { it.lineRef }.distinct().map { LineSummary(it, codes[it] ?: it) }.sortedNaturally()
        if (lines.isEmpty()) null else StopPointChoice(sp.stopPoint.stopPointRef, sp.stopPoint.name, lines)
    }

    private companion object {
        const val AREA_OVERFETCH = 6
    }
}
