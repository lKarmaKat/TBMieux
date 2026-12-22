package dev.karmakat.tbmieux.domain

import java.util.Locale

/** Mode d'une ligne, d'après `route_type` du GTFS (spec 13, P1) ; le bateau se dessine comme un bus. */
enum class LineMode { Tram, Bus, Coach, Train }

/** `route_type` GTFS (valeurs de base et étendues) ; `null` si inconnu. */
fun lineModeOfRouteType(routeType: Int?): LineMode? = when (routeType) {
    null -> null
    0, in 900..999 -> LineMode.Tram
    2, in 100..199 -> LineMode.Train
    in 200..299 -> LineMode.Coach
    3, 4, in 700..899, in 1000..1299 -> LineMode.Bus
    else -> null
}

/**
 * Mode de la ligne [code] : le GTFS d'abord ; sans lui, seule déduction sûre : les lettres A à F sont les trams. Sinon `null`
 * (inconnu : forme de pastille neutre).
 */
fun lineModeOf(routeType: Int?, code: String): LineMode? =
    lineModeOfRouteType(routeType) ?: LineMode.Tram.takeIf { code.trim().uppercase(Locale.ROOT).let { it.length == 1 && it[0] in 'A'..'F' } }
