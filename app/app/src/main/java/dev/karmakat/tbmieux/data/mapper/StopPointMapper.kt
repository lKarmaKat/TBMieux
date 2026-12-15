package dev.karmakat.tbmieux.data.mapper

import dev.karmakat.tbmieux.data.api.dto.StopPointsDiscoveryResponse
import dev.karmakat.tbmieux.domain.StopArea
import dev.karmakat.tbmieux.domain.StopPoint
import dev.karmakat.tbmieux.domain.StopsReferentiel
import dev.karmakat.tbmieux.domain.normalizeForSearch

private const val SYNTHETIC_AREA_PREFIX = "tbmieux:area:"

/**
 * Convertit stoppoints-discovery en zones + arrêts physiques.
 *
 * Piège constaté : ~25 % des arrêts n'ont pas de `StopAreaRef` (1 313 sur 5 239), presque tous
 * sans ligne desservie (inactifs). Règles :
 * - sans zone et sans ligne : conservé avec `areaRef = null` (non cherchable) ;
 * - sans zone mais avec lignes : rattaché à l'unique zone de même nom si elle est unique,
 *   sinon à une zone synthétique `tbmieux:area:<nom normalisé>` pour rester trouvable.
 */
fun StopPointsDiscoveryResponse.toDomain(): StopsReferentiel {
    class Raw(
        val ref: String,
        val areaRef: String?,
        val name: String,
        val lat: Double,
        val lon: Double,
        val lines: List<String>,
    )

    val raws = siri.stopPointsDelivery.stopPoints.mapNotNull { dto ->
        val ref = dto.stopPointRef?.value?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val name = dto.stopName?.value?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        // Sans coordonnées, l'arrêt est écarté plutôt que placé en (0, 0) (aucun cas constaté en réel).
        val lat = dto.location?.latitude ?: return@mapNotNull null
        val lon = dto.location.longitude ?: return@mapNotNull null
        Raw(
            ref = ref,
            areaRef = dto.stopAreaRef?.value?.takeIf { it.isNotBlank() },
            name = name,
            lat = lat,
            lon = lon,
            lines = dto.lines.mapNotNull { it.value?.takeIf(String::isNotBlank) }.distinct(),
        )
    }.distinctBy { it.ref }

    // Nom de zone : nom le plus fréquent parmi ses arrêts (47 zones ont des noms hétérogènes).
    val namesByArea = raws.filter { it.areaRef != null }.groupBy({ it.areaRef!! }, { it.name })
    val areaName = namesByArea.mapValues { (_, names) ->
        names.groupingBy { it }.eachCount().entries.sortedWith(compareBy({ -it.value }, { it.key })).first().key
    }
    val areasByName = areaName.entries.groupBy({ it.value }, { it.key })

    val areas = LinkedHashMap<String, StopArea>()
    areaName.forEach { (ref, name) -> areas[ref] = StopArea(ref, name) }

    val stopPoints = raws.map { raw ->
        val area = when {
            raw.areaRef != null -> raw.areaRef
            raw.lines.isEmpty() -> null
            else -> {
                val sameName = areasByName[raw.name]
                if (sameName != null && sameName.size == 1) {
                    sameName.first()
                } else {
                    val synthetic = SYNTHETIC_AREA_PREFIX + normalizeForSearch(raw.name)
                    areas.getOrPut(synthetic) { StopArea(synthetic, raw.name) }.areaRef
                }
            }
        }
        StopPoint(raw.ref, area, raw.name, raw.lat, raw.lon, raw.lines)
    }
    return StopsReferentiel(areas = areas.values.toList(), stopPoints = stopPoints)
}
