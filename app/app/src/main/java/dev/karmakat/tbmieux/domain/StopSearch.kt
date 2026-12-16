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
 * Arrêt physique desservi par une ligne (voie « par ligne » de E2). Le référentiel ne donne ni le sens de circulation de
 * l'arrêt ni son rang sur la ligne : on ne peut donc pas filtrer par direction ni ordonner par parcours.
 */
data class LineStop(val stopPointRef: String, val name: String)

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

    /** Lignes qui desservent au moins un arrêt, en tri naturel (voie « par ligne »). */
    suspend fun linesWithStops(): List<LineSummary>

    /**
     * Arrêts physiques desservis par [lineRef], **toutes directions confondues**, triés par nom (alphabétique, insensible aux
     * accents) puis identifiant : le référentiel ne fournit pas l'ordre des arrêts sur la ligne ni leur sens.
     */
    suspend fun stopsOfLine(lineRef: String): List<LineStop>

    /** Directions connues d'une ligne (lines-discovery) ; liste vide si aucune. */
    suspend fun knownDirections(lineRef: String): List<LineDirection>

    /** Tous les arrêts physiques desservis (au moins une ligne), avec coordonnées : source de la carte (C1). */
    suspend fun mapStops(): List<MapStop> = emptyList()

    /**
     * Identifiants des lignes qui desservent la zone d'arrêt de [stopPointRef] (tous ses quais : on change souvent de quai) ; sans
     * zone, les lignes de l'arrêt lui-même. Vide si l'arrêt est inconnu.
     */
    suspend fun linesServingStop(stopPointRef: String): Set<String> = emptySet()

    /** Arrêt physique desservi par son identifiant (retour de la carte vers l'ajout d'un favori) ; `null` s'il n'existe pas ou sans ligne. */
    suspend fun stopPoint(stopPointRef: String): StopPointChoice? = null
}
