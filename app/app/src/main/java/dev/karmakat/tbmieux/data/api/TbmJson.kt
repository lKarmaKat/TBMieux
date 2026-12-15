package dev.karmakat.tbmieux.data.api

import kotlinx.serialization.json.Json

/**
 * Configuration JSON partagée pour l'API TBM : l'API évolue sans préavis, on ignore donc
 * les champs inconnus et on tolère les valeurs `null` sur des champs non nullables.
 */
val TbmJson: Json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    isLenient = false
}
