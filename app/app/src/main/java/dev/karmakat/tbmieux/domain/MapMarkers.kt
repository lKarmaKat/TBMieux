package dev.karmakat.tbmieux.domain

/** Lettre d'un marqueur tram et couleur de sa ligne (ARGB). */
data class TramBadge(val code: String, val color: Int)

/**
 * Marqueur d'arrêt de la carte (spec 13, E1 et E2) : tram = rond(s) à la couleur de la ligne avec sa lettre ([trams] non vide) ;
 * sinon petit carré de bus. [ref] est le quai ouvert au toucher ; [refs] les quais que le marqueur représente.
 */
data class StopMarker(val ref: String, val point: GeoPoint, val trams: List<TramBadge>, val refs: List<String> = listOf(ref))

/** Arrêts d'une ligne dans le sens choisi (E3, E4), dessinés en anneaux ; [ordered] faux : repli sans horaires (les deux sens). */
data class LineStops(val key: CoupleKey, val color: Int, val stops: List<MapStop>, val ordered: Boolean = true)

/** Anneau d'un arrêt de la ligne ; [current] : arrêt de la fiche (plus gros, avec bulle). */
data class LineRing(val ref: String, val name: String, val point: GeoPoint, val current: Boolean)

/** Ligne sélectionnée telle que la carte la dessine. */
data class LineRings(val color: Int, val rings: List<LineRing>) {
    val current: LineRing? get() = rings.firstOrNull { it.current }
}

/** Quais de même zone regroupés sous un seul marqueur tram : distance maximale (supposée, spec 13 E2). */
const val TRAM_MERGE_METERS = 30

private fun tramBadgesOf(stop: MapStop, colors: Map<String, RouteColors>): List<TramBadge> =
    stop.lines.filter { lineModeOf(colors[it.lineRef]?.routeType, it.code) == LineMode.Tram }
        .map { TramBadge(it.code, lineBadgeColors(colors[it.lineRef], it.code).light.background) }

/**
 * Marqueurs de [stops] : les quais desservis par un tram (mixtes compris) d'une même zone, à [TRAM_MERGE_METERS] ou moins l'un de
 * l'autre, donnent un seul marqueur à plusieurs lettres ; chaque autre quai a son marqueur de bus.
 */
fun stopMarkers(stops: List<MapStop>, colors: Map<String, RouteColors>): List<StopMarker> {
    val badges = stops.associate { it.stopPointRef to tramBadgesOf(it, colors) }
    val (tram, other) = stops.partition { badges.getValue(it.stopPointRef).isNotEmpty() }
    val merged = tram.groupBy { it.areaRef ?: it.stopPointRef }.values.flatMap { clusterByProximity(it, TRAM_MERGE_METERS) }.map { quays ->
        val sorted = quays.sortedBy { it.stopPointRef }
        StopMarker(
            ref = sorted.first().stopPointRef,
            point = GeoPoint(sorted.sumOf { it.latitude } / sorted.size, sorted.sumOf { it.longitude } / sorted.size),
            trams = sorted.flatMap { badges.getValue(it.stopPointRef) }.distinctBy { it.code }.sortedBy { it.code },
            refs = sorted.map { it.stopPointRef },
        )
    }
    return merged + other.map { StopMarker(it.stopPointRef, it.position, emptyList()) }
}

/** Arrêts de la ligne : ceux des courses du sens ([sequences], toutes branches) ; sans horaires, tous les arrêts de la ligne. */
fun lineStopsOf(key: CoupleKey, color: Int, stops: List<MapStop>, sequences: List<List<String>>): LineStops {
    val refs = sequences.flatten().toSet()
    val inOrder = stops.filter { it.stopPointRef in refs }
    return if (inOrder.isNotEmpty()) {
        LineStops(key, color, inOrder)
    } else {
        LineStops(key, color, stops.filter { s -> s.lines.any { it.lineRef == key.lineRef } }, ordered = false)
    }
}

/** Anneaux à dessiner ; l'arrêt de la fiche y figure toujours. */
fun lineRingsOf(line: LineStops, current: MapStop): LineRings {
    val all = if (line.stops.any { it.stopPointRef == current.stopPointRef }) line.stops else line.stops + current
    return LineRings(line.color, all.map { LineRing(it.stopPointRef, it.name, it.position, it.stopPointRef == current.stopPointRef) })
}

/** Lignes de tram desservant au moins un arrêt de [stops] : leurs tracés restent affichés (E5). */
fun tramLinesOf(stops: List<MapStop>, colors: Map<String, RouteColors>): List<LineSummary> =
    stops.flatMap { it.lines }.distinctBy { it.lineRef }.filter { lineModeOf(colors[it.lineRef]?.routeType, it.code) == LineMode.Tram }.sortedNaturally()
