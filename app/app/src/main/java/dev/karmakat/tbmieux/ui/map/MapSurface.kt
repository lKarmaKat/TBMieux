package dev.karmakat.tbmieux.ui.map

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.karmakat.tbmieux.domain.CameraRequest
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.MapStop
import dev.karmakat.tbmieux.domain.RouteOverlay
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
)

/** Ce que la carte rapporte à l'écran. */
class MapSurfaceCallbacks(
    /** Pastille d'arrêt touchée (identifiant de l'arrêt physique). */
    val onStopTapped: (String) -> Unit,
    /** La caméra s'est arrêtée : centre (latitude, longitude) et zoom. */
    val onCameraIdle: (Double, Double, Double) -> Unit,
    /** Faux quand le fond de carte est inaccessible (repli sur un fond uni) ; vrai quand il se charge. */
    val onBaseMapAvailable: (Boolean) -> Unit,
)

/**
 * Vue de carte remplaçable : MapLibre en production ([MapLibreSurface]), un faux composable dans les tests (MapLibre natif ne tourne
 * pas sous Robolectric). Toute la logique (arrêts, fiche, favoris) est en dehors, dans [MapViewModel] et [MapScreen].
 */
interface MapSurface {
    @Composable
    fun Content(model: MapSurfaceModel, callbacks: MapSurfaceCallbacks, modifier: Modifier)
}
