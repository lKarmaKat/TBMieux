package dev.karmakat.tbmieux.domain

import java.time.Duration
import java.time.Instant

/** Position d'un bus (ou d'un tram) lue dans le flux temps réel (specs/12). */
data class VehiclePosition(
    /** Identifiant du véhicule (ex. `ineo-bus:79140`), à défaut celui de l'entité du flux. */
    val id: String,
    val lineRef: String,
    /** « 0 » ou « 1 », comme le DirectionRef. */
    val directionRef: String,
    val point: GeoPoint,
    /** Cap en degrés, `null` si absent. */
    val bearingDegrees: Float?,
    /** Instant de la position (pas celui du téléchargement). */
    val timestamp: Instant,
    /** `trip_id` du GTFS. */
    val tripId: String?,
)

/** État du flux partagé entre les écrans. */
data class VehicleFeed(
    /** Dernières positions reçues, tout le réseau, non filtrées par âge (voir [visibleFor]). */
    val positions: List<VehiclePosition> = emptyList(),
    /** Instant du dernier téléchargement réussi, `null` si aucun n'a abouti. */
    val fetchedAt: Instant? = null,
    /** Le dernier appel a échoué (réseau, HTTP ou réponse invalide) ; les positions précédentes sont conservées. */
    val lastFailed: Boolean = false,
) {
    /** « Positions des bus indisponibles » : dernier appel en échec, et aucune donnée ou donnée de plus de [VEHICLE_MAX_AGE]. */
    fun isUnavailable(now: Instant): Boolean =
        lastFailed && (fetchedAt == null || Duration.between(fetchedAt, now) > VEHICLE_MAX_AGE)
}

/** Accès aux positions ; un échec est signalé par [VehicleFeed.lastFailed], jamais par une exception (sauf annulation). */
fun interface VehiclePositionSource {
    suspend fun current(): VehicleFeed
}

/** Au-delà de cet âge, une position n'est plus affichée. */
val VEHICLE_MAX_AGE: Duration = Duration.ofMinutes(3)

/** Les bus à afficher pour une ligne dans un sens : position âgée de [VEHICLE_MAX_AGE] au plus à l'instant [now]. */
fun List<VehiclePosition>.visibleFor(lineRef: String, directionRef: String, now: Instant): List<VehiclePosition> =
    filter { it.lineRef == lineRef && it.directionRef == directionRef && Duration.between(it.timestamp, now) <= VEHICLE_MAX_AGE }

/** Bus à montrer sur une carte, et « positions indisponibles » (voir [VehicleFeed.isUnavailable]). */
data class BusLayer(
    val vehicles: List<VehiclePosition>,
    val unavailable: Boolean,
    /** Bus touché (bulle ouverte), `null` sans bulle. */
    val selectedId: String? = null,
    /** Instant du dernier toucher ou de la dernière lecture : sert à l'âge affiché dans la bulle. */
    val shownAt: Instant = Instant.EPOCH,
)

/** Ce que l'application sait d'une ligne dans un sens : pastille et libellé du sens (pas le libellé du flux). */
data class BusLine(val code: String, val destination: String, val colorLight: Int, val colorDark: Int, val tram: Boolean = false)

/** Marqueur d'un bus sur la carte (couleurs ARGB de la ligne). */
data class BusMarker(val id: String, val point: GeoPoint, val bearingDegrees: Float?, val colorLight: Int, val colorDark: Int, val tram: Boolean = false)

/** Contenu de la bulle d'un bus touché. */
data class BusBubble(val point: GeoPoint, val lineCode: String, val destination: String, val ageSeconds: Long)

private val VehiclePosition.couple: CoupleKey get() = CoupleKey(lineRef, directionRef)

fun BusLayer.markers(lines: Map<CoupleKey, BusLine>): List<BusMarker> = vehicles.mapNotNull { bus ->
    lines[bus.couple]?.let { BusMarker(bus.id, bus.point, bus.bearingDegrees, it.colorLight, it.colorDark, it.tram) }
}

/** Bulle du bus touché ; `null` sans toucher ou quand ce bus n'est plus affiché. */
fun BusLayer.bubble(lines: Map<CoupleKey, BusLine>): BusBubble? {
    val bus = vehicles.firstOrNull { it.id == selectedId } ?: return null
    val line = lines[bus.couple] ?: return null
    return BusBubble(bus.point, line.code, line.destination, Duration.between(bus.timestamp, shownAt).seconds.coerceAtLeast(0))
}
