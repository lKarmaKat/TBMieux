package dev.karmakat.tbmieux.ui.map

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.karmakat.tbmieux.domain.BusMarker
import dev.karmakat.tbmieux.domain.CameraPadding
import dev.karmakat.tbmieux.domain.CameraRequest
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.LineRings
import dev.karmakat.tbmieux.domain.StopMarker
import dev.karmakat.tbmieux.domain.MapStop
import dev.karmakat.tbmieux.domain.RouteOverlay
import dev.karmakat.tbmieux.domain.TripOverlay
import dev.karmakat.tbmieux.domain.UserFix

/** Ce que la carte doit afficher (état pur, sans MapLibre). */
data class MapSurfaceModel(
    val stops: List<MapStop>,
    val selectedStopRef: String?,
    val route: RouteOverlay?,
    val camera: CameraRequest,
    /** Centre et zoom courants (état du modèle de vue) : caméra initiale quand la vue native est (re)créée. */
    val center: GeoPoint,
    val zoom: Double,
    val dark: Boolean,
    /** Point bleu et cercle de précision ; `null` tant que la position n'est pas connue (C3). */
    val userPosition: UserFix? = null,
    /** Itinéraire d'un trajet (C4) : tracés par étape, pastilles, marche en pointillé ; `null` pour la carte des arrêts. */
    val trip: TripOverlay? = null,
    /** Texte de la bulle « Monter ici · 34 » posée sur la pastille de montée de l'étape mise en avant. */
    val tripBubbleText: String? = null,
    /** Marge de la caméra initiale : celle du volet quand « Ma position » est suivie, sinon aucune (le centre rapporté est déjà celui de la vue). */
    val initialPadding: CameraPadding = CameraPadding.None,
    /** Bus (C5) : positions brutes, sans animation ; vide hors de la fiche et de la carte d'un trajet. */
    val buses: List<BusMarker> = emptyList(),
    /** Bulle du bus touché : position et texte. */
    val busBubble: MapBusBubble? = null,
    /** Marqueurs d'arrêt à dessiner (vides quand une ligne est sélectionnée) ; [stops] reste la liste des arrêts connus. */
    val markers: List<StopMarker> = emptyList(),
    /** Tracés permanents des trams (vides quand une ligne est sélectionnée). */
    val tramTraces: List<RouteOverlay> = emptyList(),
    /** Arrêts de la ligne sélectionnée, en anneaux. */
    val line: LineRings? = null,
)

/** Bulle d'un bus, texte déjà formaté. */
data class MapBusBubble(val point: GeoPoint, val text: String)

/** Ce que la carte rapporte à l'écran. */
class MapSurfaceCallbacks(
    /** Pastille d'arrêt touchée (identifiant de l'arrêt physique). */
    val onStopTapped: (String) -> Unit,
    /** La caméra s'est arrêtée : centre (latitude, longitude) et zoom. */
    val onCameraIdle: (Double, Double, Double) -> Unit,
    /** Faux quand le fond de carte est inaccessible (repli sur un fond uni) ; vrai quand il se charge. */
    val onBaseMapAvailable: (Boolean) -> Unit,
    /** Pastille de montée ou de descente d'un itinéraire touchée (C4) : indice de l'étape. */
    val onTripStepTapped: (Int) -> Unit = {},
    /** Geste de l'utilisateur sur la carte (déplacer, zoomer) : met fin au suivi de « Ma position » (C6). */
    val onUserMovedMap: () -> Unit = {},
    /** Limites visibles à chaque fin de mouvement (C8) : onglet « Dans la zone ». */
    val onVisibleBounds: (dev.karmakat.tbmieux.domain.GeoBounds) -> Unit = {},
    /** Fin de mouvement en un seul passage (centre, zoom et limites visibles) : prioritaire sur [onCameraIdle] et [onVisibleBounds] quand il est fourni. */
    val onMapIdle: ((Double, Double, Double, dev.karmakat.tbmieux.domain.GeoBounds?) -> Unit)? = null,
    /** Marqueur de bus touché (identifiant), `null` quand le toucher tombe à côté (ferme la bulle). */
    val onBusTapped: (String?) -> Unit = {},
) {
    /** La caméra s'est arrêtée : un seul appel à [onMapIdle] s'il existe, sinon les deux rappels séparés. */
    fun idle(latitude: Double, longitude: Double, zoom: Double, bounds: dev.karmakat.tbmieux.domain.GeoBounds?) {
        val combined = onMapIdle
        if (combined != null) {
            combined(latitude, longitude, zoom, bounds)
        } else {
            onCameraIdle(latitude, longitude, zoom)
            bounds?.let(onVisibleBounds)
        }
    }
}

/**
 * Vue de carte remplaçable : MapLibre en production ([MapLibreSurface]), un faux composable dans les tests (MapLibre natif ne tourne
 * pas sous Robolectric). Toute la logique (arrêts, fiche, favoris) est en dehors, dans [MapViewModel] et [MapScreen].
 */
interface MapSurface {
    @Composable
    fun Content(model: MapSurfaceModel, callbacks: MapSurfaceCallbacks, modifier: Modifier)
}
