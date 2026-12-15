package dev.karmakat.tbmieux.data.api.dto

import kotlinx.serialization.Serializable

/** Enveloppe `{ "value": "..." }` très fréquente dans les réponses SIRI Lite. */
@Serializable
data class ValueDto(
    val value: String? = null,
)

/** Texte localisé `{ "value": "...", "lang": "fr" }`. */
@Serializable
data class LocalizedValueDto(
    val value: String? = null,
    val lang: String? = null,
)
