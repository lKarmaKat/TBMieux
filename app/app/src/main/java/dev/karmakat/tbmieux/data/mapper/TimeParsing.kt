package dev.karmakat.tbmieux.data.mapper

import java.time.Instant
import java.time.OffsetDateTime

/** Convertit un horodatage ISO 8601 (UTC « Z » ou décalage) en [Instant] ; `null` si absent ou illisible. */
internal fun parseInstant(text: String?): Instant? {
    if (text.isNullOrBlank()) return null
    return try {
        Instant.parse(text)
    } catch (_: java.time.format.DateTimeParseException) {
        try {
            OffsetDateTime.parse(text).toInstant()
        } catch (_: java.time.format.DateTimeParseException) {
            null
        }
    }
}
