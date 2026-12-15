package dev.karmakat.tbmieux.data.mapper

import dev.karmakat.tbmieux.data.db.LineDirectionEntity
import dev.karmakat.tbmieux.data.db.LineEntity
import dev.karmakat.tbmieux.data.db.StopAreaEntity
import dev.karmakat.tbmieux.data.db.StopPointEntity
import dev.karmakat.tbmieux.data.db.StopPointLineEntity
import dev.karmakat.tbmieux.domain.Line
import dev.karmakat.tbmieux.domain.StopsReferentiel
import dev.karmakat.tbmieux.domain.normalizeForSearch

/** Contenu complet des référentiels sous forme d'entités Room. */
class ReferentielEntities(
    val lines: List<LineEntity>,
    val directions: List<LineDirectionEntity>,
    val areas: List<StopAreaEntity>,
    val stopPoints: List<StopPointEntity>,
    val stopPointLines: List<StopPointLineEntity>,
)

fun toEntities(lines: List<Line>, stops: StopsReferentiel): ReferentielEntities = ReferentielEntities(
    lines = lines.map { LineEntity(it.lineRef, it.code, it.name) },
    directions = lines.flatMap { line -> line.directions.map { LineDirectionEntity(it.lineRef, it.directionRef, it.label) } },
    areas = stops.areas.map { StopAreaEntity(it.areaRef, it.name, normalizeForSearch(it.name)) },
    stopPoints = stops.stopPoints.map { StopPointEntity(it.stopPointRef, it.areaRef, it.name, it.latitude, it.longitude) },
    stopPointLines = stops.stopPoints.flatMap { sp -> sp.lineRefs.map { StopPointLineEntity(sp.stopPointRef, it) } },
)
