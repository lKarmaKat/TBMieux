package dev.karmakat.tbmieux.domain

import java.util.Locale

/** Sections de la grille de choix de ligne (specs/10), dans l'ordre d'affichage. */
enum class LineSection { Tram, Bus, Night, Other }

/** Filtre de la grille : lignes de l'arrêt déjà choisi, ou toutes les lignes (les non desservies sont alors estompées). */
enum class LineGridFilter { Served, All }

/** Lignes qui desservent l'arrêt [stop] (sa zone d'arrêt entière : un changement se fait souvent d'un quai à l'autre). */
data class ServedLines(val stop: LineStop, val lineRefs: Set<String>)

/**
 * Une pastille de la grille. [dimmed] : la ligne ne dessert pas l'arrêt choisi (affichée seulement avec « Toutes les lignes »,
 * estompée mais choisissable). [official] : couleur de `routes.txt` si le GTFS est stocké.
 */
data class LineGridItem(
    val line: LineSummary,
    val section: LineSection,
    val official: RouteColors?,
    val dimmed: Boolean,
)

data class LineGridSectionItems(val section: LineSection, val items: List<LineGridItem>)

/** Section d'une ligne : tram A à F, bus de nuit N1 à N8, bus (G, H1, H2, numéros), le reste (navettes Arena, S1, Flex'...). */
fun lineSection(code: String, name: String? = null): LineSection {
    val c = code.trim().uppercase(Locale.ROOT)
    return when (lineCategory(code, name)) {
        LineCategory.TramA, LineCategory.TramB, LineCategory.TramC, LineCategory.TramD, LineCategory.TramE, LineCategory.TramF -> LineSection.Tram
        LineCategory.Night -> LineSection.Night
        else -> if (c == "G" || c == "H1" || c == "H2" || c.firstOrNull()?.isDigit() == true) LineSection.Bus else LineSection.Other
    }
}

/** Rang des lignes en tête des bus : G, H1, H2, puis les numéros (tri naturel, « 39 Est » juste après 39). */
private fun busRank(code: String): Int = when (code.trim().uppercase(Locale.ROOT)) {
    "G" -> 0
    "H1" -> 1
    "H2" -> 2
    else -> 3
}

/** Couleur officielle exploitable (RRGGBB). */
private fun RouteColors?.hasColor(): Boolean = this?.backgroundHex?.let { it.length == 6 && it.toIntOrNull(16) != null } == true

/**
 * Une ligne est proposée si elle a une couleur : celle du GTFS ([colors] non vide), sinon, faute de GTFS, si son code n'est pas un
 * numéro inconnu (navettes de tram 1xx à 4xx, relais). Les lignes sans couleur sont masquées.
 */
fun isLineListed(line: LineSummary, colors: Map<String, RouteColors>): Boolean =
    if (colors.isNotEmpty()) colors[line.lineRef].hasColor()
    else !(lineCategory(line.code, line.name) == LineCategory.Default && line.code.trim().all(Char::isDigit))

/** Filtre proposé d'office : les lignes de l'arrêt quand il est connu et qu'il en dessert, sinon toutes. */
fun defaultLineFilter(served: ServedLines?): LineGridFilter =
    if (served != null && served.lineRefs.isNotEmpty()) LineGridFilter.Served else LineGridFilter.All

/**
 * Contenu de la grille, section par section (sections vides omises). Avec [LineGridFilter.Served] seules les lignes de l'arrêt
 * restent ; avec [LineGridFilter.All] les autres sont marquées [LineGridItem.dimmed]. Sans arrêt connu ([served] `null`), pas de filtre.
 */
fun buildLineGrid(
    lines: List<LineSummary>,
    colors: Map<String, RouteColors>,
    served: ServedLines?,
    filter: LineGridFilter,
): List<LineGridSectionItems> {
    val refs = served?.lineRefs?.takeIf { it.isNotEmpty() }
    val items = lines
        .filter { isLineListed(it, colors) }
        .filter { refs == null || filter == LineGridFilter.All || it.lineRef in refs }
        .map { LineGridItem(it, lineSection(it.code, it.name), colors[it.lineRef], dimmed = refs != null && it.lineRef !in refs) }
    val order = compareBy<LineGridItem> { if (it.section == LineSection.Bus) busRank(it.line.code) else 0 }
        .thenComparator { a, b -> LineCodeComparator.compare(a.line.code, b.line.code) }
        .thenBy { it.line.lineRef }
    return LineSection.entries.mapNotNull { section ->
        items.filter { it.section == section }.sortedWith(order).takeIf { it.isNotEmpty() }?.let { LineGridSectionItems(section, it) }
    }
}
