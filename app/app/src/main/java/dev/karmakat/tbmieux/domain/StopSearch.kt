package dev.karmakat.tbmieux.domain

import kotlinx.coroutines.flow.Flow

/**
 * Résultat de recherche : un nom d'arrêt (normalisé) qui peut recouvrir plusieurs zones homonymes
 * (322 noms de zone sont partagés par plusieurs zones dans les données TBM).
 */
data class StopGroup(
    val name: String,
    val normalizedName: String,
    val areaRefs: List<String>,
    /** Lignes desservant au moins un arrêt physique des zones du groupe. */
    val lines: List<LineSummary>,
)

/** Arrêt physique proposé au choix, avec ses lignes. */
data class StopPointChoice(
    val stopPointRef: String,
    val name: String,
    val lines: List<LineSummary>,
)

/**
 * Regroupe les zones homonymes : une seule entrée par nom normalisé ; les zones sans ligne desservie
 * ne sont pas proposées. L'ordre de [areas] (pertinence) est conservé selon la première zone de chaque nom.
 */
fun groupStopAreas(areas: List<StopArea>, linesByArea: Map<String, List<LineSummary>>): List<StopGroup> =
    areas.groupBy { normalizeForSearch(it.name) }
        .mapNotNull { (normalized, sameName) ->
            val lines = sameName.flatMap { linesByArea[it.areaRef].orEmpty() }.distinctBy { it.lineRef }.sortedNaturally()
            if (lines.isEmpty()) {
                null
            } else {
                StopGroup(sameName.first().name, normalized, sameName.map { it.areaRef }, lines)
            }
        }

/** Accès en lecture aux référentiels pour la recherche d'arrêts (implémenté sur Room). */
interface StopCatalog {
    /** Vrai tant que les référentiels sont vides (premier lancement sans réseau, téléchargement en cours). */
    val isEmpty: Flow<Boolean>

    /** Zones dont le nom contient [query], regroupées par nom normalisé. */
    suspend fun searchStops(query: String, limit: Int = 50): List<StopGroup>

    /** Arrêts physiques desservis (au moins une ligne) des zones données. */
    suspend fun stopPointsOf(areaRefs: List<String>): List<StopPointChoice>

    /** Directions connues d'une ligne (lines-discovery) ; liste vide si aucune. */
    suspend fun knownDirections(lineRef: String): List<LineDirection>
}
