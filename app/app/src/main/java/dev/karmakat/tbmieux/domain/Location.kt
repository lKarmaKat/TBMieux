package dev.karmakat.tbmieux.domain

/** Position de l'utilisateur à un instant : point et précision (rayon en mètres, `null` si inconnue). Jamais stockée ni envoyée. */
data class UserFix(val point: GeoPoint, val accuracyMeters: Float?)

/** Résultat d'une demande de position ponctuelle (specs/09 §7). */
sealed interface LocationResult {
    data class Found(val fix: UserFix) : LocationResult

    /** La localisation est désactivée dans les réglages de l'appareil. */
    data object Disabled : LocationResult

    /** Aucune position obtenue (délai écoulé, aucun fournisseur disponible, erreur du système). */
    data object Unavailable : LocationResult

    /** Le système a refusé l'accès (permission retirée entre-temps). */
    data object PermissionDenied : LocationResult
}

/**
 * Position ponctuelle de l'appareil (une seule, pas de suivi continu, rien en arrière-plan). Implémentation de production :
 * `AndroidLocationProvider` (`LocationManager`, sans Google Play Services) ; faux dans les tests.
 * L'annulation de la coroutine annule la demande en cours.
 */
fun interface LocationProvider {
    suspend fun currentLocation(): LocationResult
}

/** Constantes des arrêts proches de la position (valeurs de conception, specs/09 §3.2). */
object NearbyDefaults {
    /** Rayon maximal des arrêts proches, pour « Ma position » ET le centre de la carte (distance du quai le plus proche du groupe) : 150 pour le réduire. */
    const val RADIUS_METERS = 300
    const val LIMIT = 12
}

/** Arrêt (tous quais confondus d'un même nom) proche de la position : [stopPointRef] est le quai le plus proche, ouvert au toucher. */
data class NearbyGroup(
    val name: String,
    val stopPointRef: String,
    val distanceMeters: Int,
    val lines: List<LineSummary>,
    val quays: Int,
    /** Tous les quais du groupe (`stopPointRef`, tri alphabétique) : passages à lire, couples à réunir. */
    val quayRefs: List<String> = emptyList(),
)

/**
 * Groupes d'arrêts dont le quai le plus proche est à moins de [radiusMeters] de [origin] (distance à vol d'oiseau, haversine), regroupés par nom
 * normalisé comme la recherche (S2) : un groupe garde la distance de son quai le plus proche et l'union des lignes (tri naturel). Du plus proche au plus éloigné
 * (égalité : nom puis identifiant du quai), au plus [limit] groupes.
 */
fun nearbyGroups(
    stops: List<MapStop>,
    origin: GeoPoint,
    radiusMeters: Int = NearbyDefaults.RADIUS_METERS,
    limit: Int = NearbyDefaults.LIMIT,
): List<NearbyGroup> =
    stops.asSequence()
        .map { it to distanceMeters(origin, it.position) }
        .groupBy { normalizeForSearch(it.first.name) }
        .values
        // Le rayon s'applique au GROUPE (quai le plus proche, D1) : un groupe gardé garde tous ses quais, même au-delà du rayon.
        .filter { quays -> quays.minOf { it.second } <= radiusMeters }
        .map { quays ->
            val nearest = quays.minWith(compareBy({ it.second }, { it.first.stopPointRef }))
            NearbyGroup(
                name = nearest.first.name,
                stopPointRef = nearest.first.stopPointRef,
                distanceMeters = nearest.second.toInt(),
                lines = quays.flatMap { it.first.lines }.distinctBy { it.lineRef }.sortedNaturally(),
                quays = quays.size,
                quayRefs = quays.map { it.first.stopPointRef }.sorted(),
            )
        }
        .sortedWith(compareBy({ it.distanceMeters }, { it.name }, { it.stopPointRef }))
        .take(limit)
        .toList()

/** Cercle de précision autour de [center] : [steps] points (anneau fermé), rayon en mètres (approximation locale suffisante à l'échelle d'une précision GPS). */
fun accuracyRing(center: GeoPoint, radiusMeters: Double, steps: Int = 48): List<GeoPoint> {
    val metersPerDegreeLat = 111_320.0
    val metersPerDegreeLon = metersPerDegreeLat * kotlin.math.cos(Math.toRadians(center.latitude)).coerceAtLeast(0.01)
    val ring = (0 until steps).map { i ->
        val angle = 2 * Math.PI * i / steps
        GeoPoint(
            center.latitude + radiusMeters * kotlin.math.sin(angle) / metersPerDegreeLat,
            center.longitude + radiusMeters * kotlin.math.cos(angle) / metersPerDegreeLon,
        )
    }
    return ring + ring.first()
}
