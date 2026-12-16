package dev.karmakat.tbmieux.ui.map

import android.graphics.PointF
import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import dev.karmakat.tbmieux.domain.MapDefaults
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/** Styles OpenFreeMap (vérifiés le 16/12/2026 : `liberty` clair, `dark` sombre) et repli sans réseau. */
object MapStyles {
    const val LIGHT = "https://tiles.openfreemap.org/styles/liberty"
    const val DARK = "https://tiles.openfreemap.org/styles/dark"

    /** Fond uni (sans source ni police) : la carte reste utilisable (arrêts, tracé) quand le style est inaccessible. */
    fun fallbackJson(dark: Boolean): String {
        val color = if (dark) "#12161C" else "#E9E7E1"
        return """{"version":8,"name":"TBMieux repli","sources":{},"layers":[{"id":"fond","type":"background","paint":{"background-color":"$color"}}]}"""
    }
}

/** Jetons de couleur de la spec 8 pour les pastilles d'arrêt. */
private class StopPalette(val fill: String, val stroke: String, val clusterText: String) {
    companion object {
        fun of(dark: Boolean) = if (dark) StopPalette("#18212C", "#7DB4EE", "#0C1118") else StopPalette("#FFFFFF", "#0B5CAD", "#FFFFFF")
    }
}

/**
 * Carte MapLibre (OpenFreeMap). Arrêts en source GeoJSON avec amas natifs, tracé du couple sélectionné en couche de ligne.
 * Non testable sous Robolectric (bibliothèque native) : toute la logique est dans [MapViewModel] ; ce composable ne fait que
 * dessiner l'état et rapporter les touchers.
 */
class MapLibreSurface : MapSurface {

    @Composable
    override fun Content(model: MapSurfaceModel, callbacks: MapSurfaceCallbacks, modifier: Modifier) {
        val context = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val density = LocalDensity.current
        val current by rememberUpdatedState(model)
        val currentCallbacks by rememberUpdatedState(callbacks)
        val mapView = remember {
            configureHttpOnce()
            MapLibre.getInstance(context)
            MapView(context)
        }
        var map by remember { mutableStateOf<MapLibreMap?>(null) }
        var styleVersion by remember { mutableLongStateOf(0L) }
        var appliedCamera by remember { mutableLongStateOf(-1L) }

        DisposableEffect(mapView, lifecycle) {
            mapView.onCreate(null)
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> mapView.onStart()
                    Lifecycle.Event.ON_RESUME -> mapView.onResume()
                    Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                    Lifecycle.Event.ON_STOP -> mapView.onStop()
                    else -> Unit
                }
            }
            lifecycle.addObserver(observer)
            mapView.getMapAsync { m ->
                m.uiSettings.isAttributionEnabled = false // mention OSM affichée par l'écran, toujours visible
                m.uiSettings.isLogoEnabled = false
                m.uiSettings.isRotateGesturesEnabled = false
                m.uiSettings.isTiltGesturesEnabled = false
                m.uiSettings.isCompassEnabled = false
                m.moveCamera(
                    CameraUpdateFactory.newLatLngZoom(
                        LatLng(current.camera.target.latitude, current.camera.target.longitude),
                        current.camera.zoom,
                    ),
                )
                appliedCamera = current.camera.id
                m.addOnCameraIdleListener {
                    val position = m.cameraPosition
                    position.target?.let { currentCallbacks.onCameraIdle(it.latitude, it.longitude, position.zoom) }
                }
                m.addOnMapClickListener { latLng ->
                    handleTap(m, latLng, density.density, currentCallbacks)
                    true
                }
                map = m
            }
            onDispose {
                lifecycle.removeObserver(observer)
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
                mapView.onDestroy()
                map = null
            }
        }

        // Style : clair ou sombre selon le thème ; repli sur un fond uni si le style est inaccessible (aucun plantage).
        LaunchedEffect(map, model.dark) {
            val m = map ?: return@LaunchedEffect
            var fallbackApplied = false
            val dark = model.dark
            val palette = StopPalette.of(dark)
            val installed = Style.OnStyleLoaded { style ->
                installLayers(style, palette)
                styleVersion++
            }
            val failListener = MapView.OnDidFailLoadingMapListener { _ ->
                if (!fallbackApplied) {
                    fallbackApplied = true
                    currentCallbacks.onBaseMapAvailable(false)
                    m.setStyle(Style.Builder().fromJson(MapStyles.fallbackJson(dark)), installed)
                }
            }
            mapView.addOnDidFailLoadingMapListener(failListener)
            currentCallbacks.onBaseMapAvailable(true)
            m.setStyle(Style.Builder().fromUri(if (dark) MapStyles.DARK else MapStyles.LIGHT), installed)
            try {
                kotlinx.coroutines.awaitCancellation()
            } finally {
                mapView.removeOnDidFailLoadingMapListener(failListener)
            }
        }

        // Arrêts (amas natifs) : JSON construit hors du thread principal.
        LaunchedEffect(map, styleVersion, model.stops) {
            val m = map ?: return@LaunchedEffect
            val json = withContext(Dispatchers.Default) {
                FeatureCollection.fromFeatures(
                    model.stops.map { stop ->
                        Feature.fromGeometry(Point.fromLngLat(stop.longitude, stop.latitude)).also {
                            it.addStringProperty("ref", stop.stopPointRef)
                            it.addStringProperty("name", stop.name)
                        }
                    },
                ).toJson()
            }
            m.style?.getSourceAs<GeoJsonSource>(STOPS_SOURCE)?.setGeoJson(json)
        }

        LaunchedEffect(map, styleVersion, model.selectedStopRef) {
            val style = map?.style ?: return@LaunchedEffect
            style.getLayerAs<CircleLayer>(SELECTED_LAYER)?.setFilter(Expression.eq(Expression.get("ref"), Expression.literal(model.selectedStopRef.orEmpty())))
        }

        LaunchedEffect(map, styleVersion, model.route, model.dark) {
            val style = map?.style ?: return@LaunchedEffect
            val route = model.route
            val source = style.getSourceAs<GeoJsonSource>(ROUTE_SOURCE) ?: return@LaunchedEffect
            if (route == null) {
                source.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
            } else {
                source.setGeoJson(
                    Feature.fromGeometry(LineString.fromLngLats(route.points.map { Point.fromLngLat(it.longitude, it.latitude) })),
                )
                style.getLayerAs<LineLayer>(ROUTE_LAYER)?.setProperties(
                    PropertyFactory.lineColor(if (model.dark) route.colorDark else route.colorLight),
                )
            }
        }

        LaunchedEffect(map, model.camera.id) {
            val m = map ?: return@LaunchedEffect
            if (model.camera.id == appliedCamera) return@LaunchedEffect
            appliedCamera = model.camera.id
            m.animateCamera(
                CameraUpdateFactory.newLatLngZoom(LatLng(model.camera.target.latitude, model.camera.target.longitude), model.camera.zoom),
                CAMERA_ANIMATION_MS,
            )
        }

        AndroidView(factory = { mapView }, modifier = modifier)
    }

    private fun installLayers(style: Style, palette: StopPalette) {
        style.addSource(GeoJsonSource(ROUTE_SOURCE, FeatureCollection.fromFeatures(emptyList<Feature>())))
        style.addLayer(
            LineLayer(ROUTE_LAYER, ROUTE_SOURCE).withProperties(
                PropertyFactory.lineWidth(5f),
                PropertyFactory.lineCap("round"),
                PropertyFactory.lineJoin("round"),
                PropertyFactory.lineColor("#0B5CAD"),
            ),
        )
        style.addSource(
            GeoJsonSource(
                STOPS_SOURCE,
                FeatureCollection.fromFeatures(emptyList<Feature>()),
                GeoJsonOptions().withCluster(true).withClusterMaxZoom(MapDefaults.CLUSTER_MAX_ZOOM).withClusterRadius(44),
            ),
        )
        val hasCount = Expression.has("point_count")
        style.addLayer(
            CircleLayer(CLUSTER_LAYER, STOPS_SOURCE).withFilter(hasCount).withProperties(
                PropertyFactory.circleColor(palette.stroke),
                PropertyFactory.circleRadius(
                    Expression.step(Expression.get("point_count"), Expression.literal(15f), Expression.stop(10, 18f), Expression.stop(50, 22f)),
                ),
            ).also { it.minZoom = MapDefaults.MIN_STOP_ZOOM.toFloat() },
        )
        style.addLayer(
            SymbolLayer(CLUSTER_COUNT_LAYER, STOPS_SOURCE).withFilter(hasCount).withProperties(
                PropertyFactory.textField(Expression.get("point_count_abbreviated")),
                PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                PropertyFactory.textSize(13f),
                PropertyFactory.textColor(palette.clusterText),
                PropertyFactory.textAllowOverlap(true),
            ).also { it.minZoom = MapDefaults.MIN_STOP_ZOOM.toFloat() },
        )
        style.addLayer(
            CircleLayer(STOP_LAYER, STOPS_SOURCE).withFilter(Expression.not(hasCount)).withProperties(
                PropertyFactory.circleColor(palette.fill),
                PropertyFactory.circleRadius(7f),
                PropertyFactory.circleStrokeColor(palette.stroke),
                PropertyFactory.circleStrokeWidth(2.5f),
            ).also { it.minZoom = MapDefaults.MIN_STOP_ZOOM.toFloat() },
        )
        // Arrêt sélectionné : plein (les autres sont cerclés).
        style.addLayer(
            CircleLayer(SELECTED_LAYER, STOPS_SOURCE).withFilter(Expression.eq(Expression.get("ref"), Expression.literal(""))).withProperties(
                PropertyFactory.circleColor(palette.stroke),
                PropertyFactory.circleRadius(10f),
                PropertyFactory.circleStrokeColor(palette.fill),
                PropertyFactory.circleStrokeWidth(3f),
            ),
        )
    }

    private fun handleTap(map: MapLibreMap, latLng: LatLng, density: Float, callbacks: MapSurfaceCallbacks) {
        val point: PointF = map.projection.toScreenLocation(latLng)
        // Zone de toucher de 48 dp autour du doigt.
        val half = 24f * density
        val area = RectF(point.x - half, point.y - half, point.x + half, point.y + half)
        val features = map.queryRenderedFeatures(area, SELECTED_LAYER, STOP_LAYER, CLUSTER_LAYER)
        val feature = features.firstOrNull() ?: return
        val ref = feature.getStringProperty("ref")
        if (ref != null) {
            callbacks.onStopTapped(ref)
        } else if (feature.hasProperty("point_count")) {
            // Amas : on se rapproche pour séparer les arrêts.
            val target = (feature.geometry() as? Point)?.let { LatLng(it.latitude(), it.longitude()) } ?: latLng
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(target, map.cameraPosition.zoom + 2), CAMERA_ANIMATION_MS)
        }
    }

    private companion object {
        const val ROUTE_SOURCE = "route"
        const val ROUTE_LAYER = "route-line"
        const val STOPS_SOURCE = "stops"
        const val CLUSTER_LAYER = "stops-cluster"
        const val CLUSTER_COUNT_LAYER = "stops-cluster-count"
        const val STOP_LAYER = "stops-circle"
        const val SELECTED_LAYER = "stops-selected"
        const val CAMERA_ANIMATION_MS = 500

        @Volatile
        private var httpConfigured = false

        /** User-Agent propre sur toutes les requêtes de tuiles et de style (politique d'usage d'OpenFreeMap / OSM). */
        fun configureHttpOnce() {
            if (httpConfigured) return
            synchronized(this) {
                if (httpConfigured) return
                HttpRequestUtil.setOkHttpClient(
                    OkHttpClient.Builder()
                        .addInterceptor { chain ->
                            chain.proceed(chain.request().newBuilder().header("User-Agent", "TBMieux/${dev.karmakat.tbmieux.BuildConfig.VERSION_NAME} (Android)").build())
                        }
                        .build(),
                )
                httpConfigured = true
            }
        }
    }
}
