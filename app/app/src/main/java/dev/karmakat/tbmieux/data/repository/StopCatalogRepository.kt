package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.data.db.ReferentielDao
import dev.karmakat.tbmieux.domain.LineDirection
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.domain.StopArea
import dev.karmakat.tbmieux.domain.StopCatalog
import dev.karmakat.tbmieux.domain.StopGroup
import dev.karmakat.tbmieux.domain.StopPointChoice
import dev.karmakat.tbmieux.domain.groupStopAreas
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

    override suspend fun knownDirections(lineRef: String): List<LineDirection> = withContext(ioDispatcher) {
        dao.directionsOfLine(lineRef).map { LineDirection(it.lineRef, it.directionRef, it.label) }
    }

    private companion object {
        const val AREA_OVERFETCH = 6
    }
}
