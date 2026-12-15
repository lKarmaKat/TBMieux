package dev.karmakat.tbmieux.data.mapper

import dev.karmakat.tbmieux.data.api.dto.AnnotatedLineRefDto
import dev.karmakat.tbmieux.data.api.dto.LinesDiscoveryResponse
import dev.karmakat.tbmieux.domain.Line
import dev.karmakat.tbmieux.domain.LineDirection

fun LinesDiscoveryResponse.toDomain(): List<Line> =
    siri.linesDelivery.lines.mapNotNull { it.toDomain() }.distinctBy { it.lineRef }

internal fun AnnotatedLineRefDto.toDomain(): Line? {
    val ref = lineRef?.value?.takeIf { it.isNotBlank() } ?: return null
    // Repli si le code est absent : dernier segment significatif de la référence (bordeaux:Line:01:LOC -> 01).
    val code = lineCode?.value?.takeIf { it.isNotBlank() } ?: ref.split(':').getOrNull(2) ?: ref
    val name = lineName.firstNotNullOfOrNull { it.value?.takeIf(String::isNotBlank) } ?: code
    val directions = destinations.mapNotNull { destination ->
        val directionRef = destination.directionRef?.value?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val label = destination.placeName.firstNotNullOfOrNull { it.value?.takeIf(String::isNotBlank) }
            ?: return@mapNotNull null
        LineDirection(lineRef = ref, directionRef = directionRef, label = label)
    }.distinctBy { it.directionRef }
    return Line(lineRef = ref, code = code, name = name, directions = directions)
}
