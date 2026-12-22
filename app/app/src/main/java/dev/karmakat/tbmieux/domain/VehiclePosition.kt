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
    /** « Positions des bus indisponibles » : aucune donnée et dernier appel en échec. */
    val isUnavailable: Boolean get() = lastFailed && fetchedAt == null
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

/** Bus à montrer sur une carte, et « positions indisponibles » (aucune donnée et dernier appel en échec). */
data class BusLayer(val vehicles: List<VehiclePosition>, val unavailable: Boolean)
