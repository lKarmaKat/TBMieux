package dev.karmakat.tbmieux.domain

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max

/**
 * Carte d'un trajet (C4, specs/09 §3.5) : tout ce qui est pur (sans Android ni MapLibre) vit ici : sous-tracé d'une étape, arrêts
 * proposés pour la montée et la descente, superposition (tracés, pastilles, marche en pointillé) et cadrage de la caméra.
 */

// --- Arrêts proposés (choisir sur la carte dans une étape, §3.6) -----------------------------------------------------------

/** Tous les arrêts desservis par au moins une séquence du couple ligne + sens (montée possible). */
fun stopsOfSequences(sequences: List<List<String>>): Set<String> = sequences.flatten().toSet()

/** Arrêts dans l'ordre du parcours : première apparition dans les séquences (les variantes sont fusionnées). */
fun orderedStopRefs(sequences: List<List<String>>): List<String> = LinkedHashSet<String>().also { set -> sequences.forEach(set::addAll) }.toList()

/**
 * Pour chaque arrêt de [refs], la référence de l'arrêt qui le suit dans le sens (première séquence qui le contient, hors terminus).
 * Sert à distinguer deux quais de même nom sans numéro : « vers <arrêt suivant> ».
 */
fun nextStopRefs(sequences: List<List<String>>, refs: Set<String>): Map<String, String> {
    val result = LinkedHashMap<String, String>()
    for (ref in refs) {
        for (sequence in sequences) {
            val next = sequence.getOrNull(sequence.indexOf(ref) + 1)
            if (sequence.contains(ref) && next != null && next != ref) {
                result[ref] = next
                break
            }
        }
    }
    return result
}

/**
 * Arrêts situés APRÈS [boardStopRef] dans le sens du couple : pour chaque séquence qui contient la montée, les arrêts qui la suivent
 * (première occurrence de la montée, une boucle pouvant repasser par le même arrêt). Vide si aucune séquence ne contient la montée.
 */
fun stopsAfter(sequences: List<List<String>>, boardStopRef: String): Set<String> {
    val result = LinkedHashSet<String>()
    for (sequence in sequences) {
        val index = sequence.indexOf(boardStopRef)
        if (index >= 0) result += sequence.subList(index + 1, sequence.size)
    }
    result.remove(boardStopRef)
    return result
}

// --- Sous-tracé -----------------------------------------------------------------------------------------------------

private const val METERS_PER_DEGREE = 111_320.0

/** Projection d'un point sur un tracé : segment, position (0 à 1) dans le segment, point projeté et distance. */
private class Projection(val segment: Int, val t: Double, val point: GeoPoint, val distance: Double) {
    fun isAfter(other: Projection) = segment > other.segment || (segment == other.segment && t >= other.t)
}

private fun project(shape: List<GeoPoint>, target: GeoPoint): Projection {
    val kx = cos(Math.toRadians(target.latitude)) * METERS_PER_DEGREE
    var best: Projection? = null
    for (i in 0 until shape.size - 1) {
        val a = shape[i]
        val b = shape[i + 1]
        val ax = (a.longitude - target.longitude) * kx
        val ay = (a.latitude - target.latitude) * METERS_PER_DEGREE
        val bx = (b.longitude - target.longitude) * kx
        val by = (b.latitude - target.latitude) * METERS_PER_DEGREE
        val dx = bx - ax
        val dy = by - ay
        val length2 = dx * dx + dy * dy
        val t = if (length2 == 0.0) 0.0 else ((-ax * dx - ay * dy) / length2).coerceIn(0.0, 1.0)
        val distance = hypot(ax + t * dx, ay + t * dy)
        if (best == null || distance < best.distance) {
            best = Projection(i, t, GeoPoint(a.latitude + (b.latitude - a.latitude) * t, a.longitude + (b.longitude - a.longitude) * t), distance)
        }
    }
    return checkNotNull(best)
}

/**
 * Partie du tracé [shape] entre l'arrêt [from] et l'arrêt [to] (`null` = jusqu'au bout). Les arrêts sont projetés sur le tracé. Si
 * la descente se projette avant la montée (tracé non orienté comme la course, boucle), le tracé entier est rendu : mieux vaut trop
 * de ligne que pas de ligne. Un tracé de moins de deux points rend une droite entre les arrêts.
 */
fun subPath(shape: List<GeoPoint>, from: GeoPoint, to: GeoPoint?): List<GeoPoint> {
    if (shape.size < 2) return listOfNotNull(from, to)
    val start = project(shape, from)
    val end = to?.let { project(shape, it) }
    if (end != null && !end.isAfter(start)) return shape
    val lastIndex = end?.segment ?: (shape.size - 2)
    return buildList {
        add(start.point)
        for (i in (start.segment + 1)..lastIndex) add(shape[i])
        if (end != null) add(end.point) else add(shape.last())
    }.distinct()
}

// --- Superposition de la carte ---------------------------------------------------------------------------------------

enum class MarkerKind { Board, Alight }

/** Morceau de tracé : [stepIndex] est l'étape de l'itinéraire, `null` pour une marche entre deux étapes (en pointillé). */
data class OverlaySegment(
    val stepIndex: Int?,
    val points: List<GeoPoint>,
    val colorLight: Int,
    val colorDark: Int,
    val dashed: Boolean,
)

/** Pastille de montée ou de descente d'une étape. */
data class OverlayMarker(
    val stepIndex: Int,
    val kind: MarkerKind,
    val point: GeoPoint,
    val stopName: String,
    val lineCode: String,
    val colorLight: Int,
    val colorDark: Int,
)

/** Itinéraire dessiné ; [selectedStep] est l'étape mise en avant (les autres sont atténuées), `null` si aucune. */
data class TripOverlay(
    val itineraryIndex: Int,
    val segments: List<OverlaySegment>,
    val markers: List<OverlayMarker>,
    val selectedStep: Int?,
) {
    /** Étape dont la pastille de montée porte la bulle « Monter ici » : l'étape choisie, sinon la première dessinée. */
    val bubbleMarker: OverlayMarker?
        get() {
            val boards = markers.filter { it.kind == MarkerKind.Board }
            return boards.firstOrNull { it.stepIndex == selectedStep } ?: boards.firstOrNull()
        }

    val isEmpty: Boolean get() = segments.isEmpty() && markers.isEmpty()

    /** Tous les points dessinés (cadrage de la caméra). */
    fun allPoints(): List<GeoPoint> = segments.flatMap { it.points } + markers.map { it.point }

    fun pointsOfStep(stepIndex: Int): List<GeoPoint> =
        segments.filter { it.stepIndex == stepIndex }.flatMap { it.points } + markers.filter { it.stepIndex == stepIndex }.map { it.point }

    fun withSelectedStep(step: Int?): TripOverlay = copy(selectedStep = step)
}

/** Couleur de la marche (gris neutre lisible sur les deux fonds), ARGB. */
const val WALK_COLOR_LIGHT: Int = 0xFF5F6B7A.toInt()
const val WALK_COLOR_DARK: Int = 0xFFA9B4C2.toInt()

/** En dessous de cette distance, deux arrêts de correspondance sont « le même endroit » : pas de marche à dessiner. */
const val MIN_WALK_METERS = 15.0

/**
 * Construit la superposition de l'itinéraire [steps] : le tracé GTFS de chaque étape (sous-tracé entre montée et descente) dans la
 * couleur de sa ligne, les pastilles de montée et de descente, la marche en pointillé entre la descente d'une étape et la montée de
 * la suivante. Une étape dont l'arrêt de montée est inconnu n'est pas dessinée ; une étape sans arrêt de descente (favori converti)
 * montre la ligne depuis la montée jusqu'au bout.
 *
 * @param shapes tracés par (ligne, sens) ; absent ou court = droite entre les arrêts.
 * @param positions position de chaque arrêt physique.
 * @param colors couleurs (clair, sombre) de la ligne d'une étape.
 */
fun buildTripOverlay(
    itineraryIndex: Int,
    steps: List<Step>,
    shapes: Map<Pair<String, String>, List<GeoPoint>>,
    positions: Map<String, GeoPoint>,
    colors: (Step) -> Pair<Int, Int>,
    selectedStep: Int? = null,
): TripOverlay {
    val segments = ArrayList<OverlaySegment>()
    val markers = ArrayList<OverlayMarker>()
    var previousAlight: GeoPoint? = null
    steps.forEachIndexed { index, step ->
        val board = positions[step.boardStopRef]
        if (board == null) {
            previousAlight = null
            return@forEachIndexed
        }
        val alight = if (step.hasAlight) positions[step.alightStopRef] else null
        val (light, dark) = colors(step)
        val shape = shapes[step.lineRef to step.directionRef].orEmpty()
        val path = if (step.hasAlight && alight == null) listOf(board) else subPath(shape, board, alight)
        previousAlight?.let { from ->
            if (distanceMeters(from, board) >= MIN_WALK_METERS) segments += OverlaySegment(null, listOf(from, board), WALK_COLOR_LIGHT, WALK_COLOR_DARK, dashed = true)
        }
        if (path.size >= 2) segments += OverlaySegment(index, path, light, dark, dashed = false)
        markers += OverlayMarker(index, MarkerKind.Board, board, step.boardStopName, step.lineCode, light, dark)
        if (alight != null) markers += OverlayMarker(index, MarkerKind.Alight, alight, step.alightStopName, step.lineCode, light, dark)
        previousAlight = alight
    }
    return TripOverlay(itineraryIndex, segments, markers, selectedStep)
}

/** Centre et zoom qui cadrent [points] (plus un petit rapport d'échelle : l'ensemble tient dans la partie haute de l'écran). */
fun frameOf(points: List<GeoPoint>): Pair<GeoPoint, Double>? {
    if (points.isEmpty()) return null
    val minLat = points.minOf { it.latitude }
    val maxLat = points.maxOf { it.latitude }
    val minLon = points.minOf { it.longitude }
    val maxLon = points.maxOf { it.longitude }
    val center = GeoPoint((minLat + maxLat) / 2, (minLon + maxLon) / 2)
    val spread = max(
        distanceMeters(GeoPoint(minLat, center.longitude), GeoPoint(maxLat, center.longitude)),
        distanceMeters(GeoPoint(center.latitude, minLon), GeoPoint(center.latitude, maxLon)),
    )
    val zoom = when {
        spread < 150 -> MapDefaults.STOP_ZOOM
        spread < 500 -> 16.0
        spread < 1_200 -> 15.0
        spread < 2_800 -> 14.0
        spread < 6_000 -> 13.0
        spread < 12_000 -> 12.0
        else -> 11.0
    }
    return center to zoom
}
