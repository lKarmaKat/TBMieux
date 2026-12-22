package dev.karmakat.tbmieux.ui.map

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSavedStateRegistryOwner
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import dev.karmakat.tbmieux.domain.MapDefaults
import dev.karmakat.tbmieux.domain.accuracyRing
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlinx.coroutines.withTimeoutOrNull

/** Styles OpenFreeMap (vérifiés le 16/12/2026 : `liberty` clair, `dark` sombre) et repli sans réseau. */
object MapStyles {
    const val LIGHT = "https://tiles.openfreemap.org/styles/liberty"
    const val DARK = "https://tiles.openfreemap.org/styles/dark"

    /**
     * Fond uni (sans source ni police : aucun texte n'est dessiné en repli, voir `installLayers`) : la carte reste utilisable
     * (arrêts, tracé) quand le style est inaccessible.
     */
    fun fallbackJson(dark: Boolean): String {
        val color = if (dark) "#12161C" else "#E9E7E1"
        return """{"version":8,"name":"TBMieux repli","sources":{},"layers":[{"id":"fond","type":"background","paint":{"background-color":"$color"}}]}"""
    }
}

/** Jetons de couleur de la spec 8 pour les pastilles d'arrêt. */
private class StopPalette(val fill: String, val stroke: String, val clusterText: String, val bubbleText: String, val bubbleHalo: String, val busStroke: String) {
    companion object {
        fun of(dark: Boolean) =
            if (dark) StopPalette("#18212C", "#7DB4EE", "#0C1118", "#FFFFFF", "#12161C", "#FFFFFF") else StopPalette("#FFFFFF", "#0B5CAD", "#FFFFFF", "#0B1220", "#FFFFFF", "#0B1220")
    }
}

/** GeoJSON de l'itinéraire d'un trajet (C4) : tracés, marche, pastilles et bulle. Pur, donc exécutable hors du thread principal. */
private object TripGeoJson {
    class Json(val lines: String, val markers: String, val bubble: String)

    private fun hex(argb: Int) = "#%06X".format(argb and 0xFFFFFF)

    fun build(trip: dev.karmakat.tbmieux.domain.TripOverlay?, dark: Boolean, bubbleText: String?): Json {
        val none = FeatureCollection.fromFeatures(emptyList<Feature>()).toJson()
        if (trip == null) return Json(none, none, none)
        val selected = trip.selectedStep
        // Étape mise en avant : les autres sont atténuées (la marche garde sa teinte).
        fun dimmed(step: Int?) = selected != null && step != null && step != selected
        val lines = FeatureCollection.fromFeatures(
            trip.segments.filter { it.points.size >= 2 }.map { segment ->
                Feature.fromGeometry(LineString.fromLngLats(segment.points.map { Point.fromLngLat(it.longitude, it.latitude) })).also {
                    it.addStringProperty("color", hex(if (dark) segment.colorDark else segment.colorLight))
                    it.addBooleanProperty("dashed", segment.dashed)
                    it.addBooleanProperty("dim", dimmed(segment.stepIndex))
                    segment.stepIndex?.let { step -> it.addNumberProperty("step", step) }
                }
            },
        ).toJson()
        val markers = FeatureCollection.fromFeatures(
            trip.markers.map { marker ->
                Feature.fromGeometry(Point.fromLngLat(marker.point.longitude, marker.point.latitude)).also {
                    it.addStringProperty("color", hex(if (dark) marker.colorDark else marker.colorLight))
                    it.addStringProperty("kind", if (marker.kind == dev.karmakat.tbmieux.domain.MarkerKind.Board) "board" else "alight")
                    it.addBooleanProperty("dim", dimmed(marker.stepIndex))
                    it.addNumberProperty("step", marker.stepIndex)
                }
            },
        ).toJson()
        val anchor = trip.bubbleMarker
        val bubble = if (anchor == null || bubbleText == null) {
            none
        } else {
            Feature.fromGeometry(Point.fromLngLat(anchor.point.longitude, anchor.point.latitude)).also { it.addStringProperty("text", bubbleText) }.toJson()
        }
        return Json(lines, markers, bubble)
    }
}

/**
 * Carte MapLibre (OpenFreeMap). Arrêts en source GeoJSON avec amas natifs, tracé du couple sélectionné en couche de ligne.
 * Non testable sous Robolectric (bibliothèque native) : toute la logique est dans [MapViewModel] ; ce composable ne fait que
 * dessiner l'état et rapporter les touchers.
 */
class MapLibreSurface : MapSurface {

    /** Crée la vue MapLibre ; `null` si la bibliothèque native ne se charge pas (`UnsatisfiedLinkError`, erreur d'initialisation...). */
    private fun createMapView(context: Context): MapView? = try {
        MapBootstrap.start(
            initLibrary = { MapLibre.getInstance(context) },
            configureHttp = ::configureHttpOnce,
        )
        MapView(context)
    } catch (e: LinkageError) {
        Log.e("MapLibreSurface", "MapLibre indisponible : carte sans fond", e)
        MapDiagnostics.record("bibliothèque de carte : ${MapHttp.describe(e)}")
        null
    } catch (e: RuntimeException) {
        Log.e("MapLibreSurface", "MapLibre n'a pas pu démarrer : carte sans fond", e)
        MapDiagnostics.record("démarrage de la carte : ${MapHttp.describe(e)}")
        null
    }

    @Composable
    override fun Content(model: MapSurfaceModel, callbacks: MapSurfaceCallbacks, modifier: Modifier) {
        val context = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val density = LocalDensity.current
        val current by rememberUpdatedState(model)
        val currentCallbacks by rememberUpdatedState(callbacks)
        // Bibliothèque native absente ou incompatible (ABI, appareil exotique) : jamais de plantage, repli « sans fond de carte ».
        val mapView = remember { createMapView(context) }
        if (mapView == null) {
            LaunchedEffect(Unit) { currentCallbacks.onBaseMapAvailable(false) }
            Box(modifier)
            return
        }
        var map by remember { mutableStateOf<MapLibreMap?>(null) }
        var styleVersion by remember { mutableLongStateOf(0L) }
        var appliedCamera by remember { mutableLongStateOf(-1L) }

        val stateRegistry = LocalSavedStateRegistryOwner.current.savedStateRegistry
        DisposableEffect(mapView, lifecycle) {
            // État de la vue native (rotation, processus tué) : relayé par le registre d'état de l'écran.
            val restored = runCatching { stateRegistry.consumeRestoredStateForKey(SAVED_STATE_KEY) }.getOrNull()
            mapView.onCreate(restored)
            runCatching { stateRegistry.unregisterSavedStateProvider(SAVED_STATE_KEY) }
            runCatching {
                stateRegistry.registerSavedStateProvider(SAVED_STATE_KEY) { android.os.Bundle().also { mapView.onSaveInstanceState(it) } }
            }
            val memoryCallbacks = object : ComponentCallbacks2 {
                override fun onConfigurationChanged(newConfig: Configuration) = Unit

                @Deprecated("Remplacé par onTrimMemory")
                override fun onLowMemory() = mapView.onLowMemory()

                override fun onTrimMemory(level: Int) {
                    if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) mapView.onLowMemory()
                }
            }
            context.registerComponentCallbacks(memoryCallbacks)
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
                // Caméra initiale : centre et zoom courants du modèle de vue (après une rotation : là où l'utilisateur était), pas la
                // dernière demande de déplacement.
                // Pendant le suivi de « Ma position », la marge du volet s'applique aussi à la caméra recréée (rotation, thème).
                val pad = current.initialPadding
                m.moveCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder()
                            .target(LatLng(current.center.latitude, current.center.longitude))
                            .zoom(current.zoom)
                            .padding(0.0, pad.topDp * density.density.toDouble(), 0.0, pad.bottomDp * density.density.toDouble())
                            .build(),
                    ),
                )
                appliedCamera = current.camera.id
                // Un geste (et non un déplacement demandé par l'écran) : l'utilisateur reprend la main, le suivi de « Ma position » s'arrête.
                m.addOnCameraMoveStartedListener { reason ->
                    if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) currentCallbacks.onUserMovedMap()
                }
                m.addOnCameraIdleListener {
                    val position = m.cameraPosition
                    val bounds = runCatching { m.projection.visibleRegion.latLngBounds }.getOrNull()
                        ?.let { b -> dev.karmakat.tbmieux.domain.GeoBounds(b.latitudeSouth, b.longitudeWest, b.latitudeNorth, b.longitudeEast) }
                    position.target?.let { currentCallbacks.idle(it.latitude, it.longitude, position.zoom, bounds) }
                }
                m.addOnMapClickListener { latLng ->
                    handleTap(m, latLng, density.density, currentCallbacks)
                    true
                }
                map = m
            }
            onDispose {
                context.unregisterComponentCallbacks(memoryCallbacks)
                runCatching { stateRegistry.unregisterSavedStateProvider(SAVED_STATE_KEY) }
                lifecycle.removeObserver(observer)
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
                mapView.onDestroy()
                map = null
            }
        }

        // Style : clair ou sombre selon le thème. Le repli sur un fond uni n'intervient que si le style lui-même n'a pas pu se charger
        // après deux essais (une erreur ponctuelle de ressource, tuile ou police, ne change rien), et la carte revient au vrai style
        // dès qu'il redevient joignable (sondage périodique, sans toucher au fond uni tant qu'il ne l'est pas).
        LaunchedEffect(map, model.dark) {
            val m = map ?: return@LaunchedEffect
            val dark = model.dark
            val palette = StopPalette.of(dark)
            val styleUri = if (dark) MapStyles.DARK else MapStyles.LIGHT
            val outcomes = Channel<Boolean>(Channel.UNLIMITED)
            var waiting = false
            val loadedReal = Style.OnStyleLoaded { style ->
                MapDiagnostics.clear()
                installLayers(context, style, palette, withText = true)
                styleVersion++
                outcomes.trySend(true)
            }
            val loadedFallback = Style.OnStyleLoaded { style ->
                installLayers(context, style, palette, withText = false)
                styleVersion++
            }
            val failListener = MapView.OnDidFailLoadingMapListener { _ -> if (waiting) outcomes.trySend(false) }
            mapView.addOnDidFailLoadingMapListener(failListener)
            try {
                while (true) {
                    currentCallbacks.onBaseMapAvailable(true)
                    var loaded = false
                    var tries = 0
                    while (!loaded && tries < STYLE_MAX_TRIES) {
                        if (tries > 0) delay(STYLE_RETRY_DELAY_MS)
                        while (outcomes.tryReceive().isSuccess) Unit
                        // Le style est téléchargé par le client OkHttp de l'application (celui des appels TBM, qui fonctionne) puis
                        // donné à MapLibre en JSON : la cause d'un échec est ainsi connue et affichée.
                        val json = fetchStyleOrNull(styleUri)
                        if (json != null) {
                            waiting = true
                            m.setStyle(Style.Builder().fromJson(json), loadedReal)
                            loaded = withTimeoutOrNull(STYLE_LOAD_TIMEOUT_MS) { outcomes.receive() } ?: false.also {
                                MapDiagnostics.record("style : délai dépassé après ${STYLE_LOAD_TIMEOUT_MS / 1000} s")
                            }
                            waiting = false
                        }
                        tries++
                    }
                    if (loaded) kotlinx.coroutines.awaitCancellation()
                    currentCallbacks.onBaseMapAvailable(false)
                    m.setStyle(Style.Builder().fromJson(MapStyles.fallbackJson(dark)), loadedFallback)
                    do {
                        delay(STYLE_PROBE_DELAY_MS)
                    } while (fetchStyleOrNull(styleUri) == null)
                }
            } finally {
                mapView.removeOnDidFailLoadingMapListener(failListener)
            }
        }

        // Marqueurs d'arrêt (amas natifs) : images et JSON construits hors du thread principal.
        LaunchedEffect(map, styleVersion, model.markers) {
            val m = map ?: return@LaunchedEffect
            val markers = model.markers
            val (json, images) = withContext(Dispatchers.Default) {
                val images = markers.map { it.trams }.distinct().associate { trams ->
                    if (trams.isEmpty()) {
                        MapMarkerImages.BUS_STOP to MapMarkerImages.busStop(context)
                    } else {
                        MapMarkerImages.tramName(trams) to MapMarkerImages.tram(context, trams)
                    }
                }
                FeatureCollection.fromFeatures(
                    markers.map { marker ->
                        Feature.fromGeometry(Point.fromLngLat(marker.point.longitude, marker.point.latitude)).also {
                            it.addStringProperty("ref", marker.ref)
                            it.addStringProperty("icon", if (marker.trams.isEmpty()) MapMarkerImages.BUS_STOP else MapMarkerImages.tramName(marker.trams))
                        }
                    },
                ).toJson() to images
            }
            val style = m.style ?: return@LaunchedEffect
            images.forEach { (name, bitmap) -> style.addImage(name, bitmap) }
            style.getSourceAs<GeoJsonSource>(STOPS_SOURCE)?.setGeoJson(json)
        }

        // Tracés permanents des trams (E5).
        LaunchedEffect(map, styleVersion, model.tramTraces, model.dark) {
            val m = map ?: return@LaunchedEffect
            val traces = model.tramTraces
            val dark = model.dark
            val json = withContext(Dispatchers.Default) {
                FeatureCollection.fromFeatures(
                    traces.map { trace ->
                        Feature.fromGeometry(LineString.fromLngLats(trace.points.map { Point.fromLngLat(it.longitude, it.latitude) })).also {
                            it.addStringProperty("color", "#%06X".format((if (dark) trace.colorDark else trace.colorLight) and 0xFFFFFF))
                        }
                    },
                ).toJson()
            }
            m.style?.getSourceAs<GeoJsonSource>(TRACES_SOURCE)?.setGeoJson(json)
        }

        // Ligne sélectionnée (E3, E4) : anneaux et bulle du nom de l'arrêt courant.
        LaunchedEffect(map, styleVersion, model.line) {
            val style = map?.style ?: return@LaunchedEffect
            val line = model.line
            if (line != null) {
                style.getLayerAs<CircleLayer>(RING_LAYER)?.setProperties(PropertyFactory.circleStrokeColor("#%06X".format(line.color and 0xFFFFFF)))
            }
            style.getSourceAs<GeoJsonSource>(RING_SOURCE)?.setGeoJson(
                FeatureCollection.fromFeatures(
                    line?.rings.orEmpty().map { ring ->
                        Feature.fromGeometry(Point.fromLngLat(ring.point.longitude, ring.point.latitude)).also {
                            it.addStringProperty("ref", ring.ref)
                            it.addBooleanProperty("current", ring.current)
                        }
                    },
                ),
            )
            val current = line?.current
            val bubbles = if (line == null || current == null) {
                emptyList()
            } else {
                val image = "bubble-${line.color}-${current.name}"
                style.addImage(image, MapMarkerImages.bubble(context, current.name, line.color))
                listOf(Feature.fromGeometry(Point.fromLngLat(current.point.longitude, current.point.latitude)).also { it.addStringProperty("icon", image) })
            }
            style.getSourceAs<GeoJsonSource>(LINE_BUBBLE_SOURCE)?.setGeoJson(FeatureCollection.fromFeatures(bubbles))
        }

        // Point bleu et cercle de précision (position ponctuelle de l'utilisateur, C3) : rien d'autre n'est dessiné sans position.
        LaunchedEffect(map, styleVersion, model.userPosition) {
            val style = map?.style ?: return@LaunchedEffect
            val fix = model.userPosition
            val dot = style.getSourceAs<GeoJsonSource>(USER_SOURCE) ?: return@LaunchedEffect
            val accuracy = style.getSourceAs<GeoJsonSource>(USER_ACCURACY_SOURCE) ?: return@LaunchedEffect
            if (fix == null) {
                dot.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
                accuracy.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
            } else {
                dot.setGeoJson(Feature.fromGeometry(Point.fromLngLat(fix.point.longitude, fix.point.latitude)))
                val radius = fix.accuracyMeters?.toDouble()?.takeIf { it >= MIN_ACCURACY_RING_METERS }?.coerceAtMost(MAX_ACCURACY_RING_METERS)
                if (radius == null) {
                    accuracy.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
                } else {
                    val ring = accuracyRing(fix.point, radius).map { Point.fromLngLat(it.longitude, it.latitude) }
                    accuracy.setGeoJson(Feature.fromGeometry(Polygon.fromLngLats(listOf(ring))))
                }
            }
        }

        LaunchedEffect(map, styleVersion, model.selectedStopRef, model.markers) {
            val style = map?.style ?: return@LaunchedEffect
            // Marqueur tram regroupé : il porte la référence de son premier quai, pas forcément celui affiché.
            val selected = model.markers.firstOrNull { model.selectedStopRef in it.refs }?.ref ?: model.selectedStopRef
            style.getLayerAs<CircleLayer>(SELECTED_LAYER)?.setFilter(Expression.eq(Expression.get("ref"), Expression.literal(selected.orEmpty())))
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

        // Itinéraire d'un trajet (C4) : tracés par étape, marche en pointillé, pastilles et bulle ; JSON construit hors du thread principal.
        LaunchedEffect(map, styleVersion, model.trip, model.tripBubbleText, model.dark) {
            val m = map ?: return@LaunchedEffect
            val trip = model.trip
            val dark = model.dark
            val bubbleText = model.tripBubbleText
            val json = withContext(Dispatchers.Default) { TripGeoJson.build(trip, dark, bubbleText) }
            val style = m.style ?: return@LaunchedEffect
            style.getSourceAs<GeoJsonSource>(TRIP_LINES_SOURCE)?.setGeoJson(json.lines)
            style.getSourceAs<GeoJsonSource>(TRIP_MARKERS_SOURCE)?.setGeoJson(json.markers)
            style.getSourceAs<GeoJsonSource>(TRIP_BUBBLE_SOURCE)?.setGeoJson(json.bubble)
        }

        // Bus (C5) : la source est remplacée d'un coup à chaque actualisation (aucune animation) ; la caméra n'est pas touchée.
        LaunchedEffect(map, styleVersion, model.buses, model.busBubble, model.dark) {
            val style = map?.style ?: return@LaunchedEffect
            val source = style.getSourceAs<GeoJsonSource>(BUS_SOURCE) ?: return@LaunchedEffect
            val dark = model.dark
            source.setGeoJson(
                FeatureCollection.fromFeatures(
                    model.buses.map { bus ->
                        Feature.fromGeometry(Point.fromLngLat(bus.point.longitude, bus.point.latitude)).also {
                            it.addStringProperty("id", bus.id)
                            it.addStringProperty("icon", if (bus.tram) MapMarkerImages.VEHICLE_TRAM else MapMarkerImages.VEHICLE_BUS)
                            it.addStringProperty("color", "#%06X".format((if (dark) bus.colorDark else bus.colorLight) and 0xFFFFFF))
                            bus.bearingDegrees?.let { bearing -> it.addNumberProperty("bearing", bearing) }
                        }
                    },
                ),
            )
            val bubble = model.busBubble
            style.getSourceAs<GeoJsonSource>(BUS_BUBBLE_SOURCE)?.setGeoJson(
                FeatureCollection.fromFeatures(
                    listOfNotNull(bubble).map { b ->
                        Feature.fromGeometry(Point.fromLngLat(b.point.longitude, b.point.latitude)).also { it.addStringProperty("text", b.text) }
                    },
                ),
            )
        }

        LaunchedEffect(map, model.camera.id) {
            val m = map ?: return@LaunchedEffect
            if (model.camera.id == appliedCamera) return@LaunchedEffect
            appliedCamera = model.camera.id
            // La marge masquée (volet, recherche) décale le centre visible : la cible est centrée dans la zone non masquée (C6).
            val pad = model.camera.padding
            val position = CameraPosition.Builder()
                .target(LatLng(model.camera.target.latitude, model.camera.target.longitude))
                .zoom(model.camera.zoom)
                .padding(0.0, pad.topDp * density.density.toDouble(), 0.0, pad.bottomDp * density.density.toDouble())
                .build()
            m.animateCamera(CameraUpdateFactory.newCameraPosition(position), CAMERA_ANIMATION_MS)
        }

        AndroidView(factory = { mapView }, modifier = modifier)
    }

    /** [withText] faux (style de repli sans police) : aucune couche de texte, les amas s'affichent sans leur nombre. */
    private fun installLayers(context: Context, style: Style, palette: StopPalette, withText: Boolean) {
        // Tracés des trams, fins, sous tout le reste.
        style.addSource(GeoJsonSource(TRACES_SOURCE, FeatureCollection.fromFeatures(emptyList<Feature>())))
        style.addLayer(
            LineLayer(TRACES_LAYER, TRACES_SOURCE).withProperties(
                PropertyFactory.lineColor(Expression.toColor(Expression.get("color"))),
                PropertyFactory.lineWidth(2.5f),
                PropertyFactory.lineCap("round"),
                PropertyFactory.lineJoin("round"),
            ),
        )
        style.addSource(GeoJsonSource(ROUTE_SOURCE, FeatureCollection.fromFeatures(emptyList<Feature>())))
        style.addLayer(
            LineLayer(ROUTE_LAYER, ROUTE_SOURCE).withProperties(
                PropertyFactory.lineWidth(5f),
                PropertyFactory.lineCap("round"),
                PropertyFactory.lineJoin("round"),
                PropertyFactory.lineColor("#0B5CAD"),
            ),
        )
        installTripLayers(style, palette, withText)
        // Position de l'utilisateur sous les arrêts : cercle de précision puis point bleu cerclé de blanc.
        style.addSource(GeoJsonSource(USER_ACCURACY_SOURCE, FeatureCollection.fromFeatures(emptyList<Feature>())))
        style.addLayer(
            FillLayer(USER_ACCURACY_LAYER, USER_ACCURACY_SOURCE).withProperties(
                PropertyFactory.fillColor(USER_BLUE),
                PropertyFactory.fillOpacity(0.15f),
            ),
        )
        style.addSource(GeoJsonSource(USER_SOURCE, FeatureCollection.fromFeatures(emptyList<Feature>())))
        style.addLayer(
            CircleLayer(USER_LAYER, USER_SOURCE).withProperties(
                PropertyFactory.circleColor(USER_BLUE),
                PropertyFactory.circleRadius(8f),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(3f),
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
            ), // groupes à chiffres : à tout zoom (sous 14, seuls les groupes sont dessinés)
        )
        if (withText) {
            style.addLayer(
                SymbolLayer(CLUSTER_COUNT_LAYER, STOPS_SOURCE).withFilter(hasCount).withProperties(
                    PropertyFactory.textField(Expression.get("point_count_abbreviated")),
                    PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                    PropertyFactory.textSize(13f),
                    PropertyFactory.textColor(palette.clusterText),
                    PropertyFactory.textAllowOverlap(true),
                ),
            )
        }
        // Arrêt sélectionné sans ligne (sens encore inconnu) : halo sous son marqueur.
        style.addLayer(
            CircleLayer(SELECTED_LAYER, STOPS_SOURCE).withFilter(Expression.eq(Expression.get("ref"), Expression.literal(""))).withProperties(
                PropertyFactory.circleColor(palette.stroke),
                PropertyFactory.circleOpacity(0.35f),
                PropertyFactory.circleRadius(18f),
            ).also { it.minZoom = MapDefaults.MIN_STOP_ZOOM.toFloat() }, // rien d'individuel sous le zoom 14 (D4)
        )
        style.addLayer(
            SymbolLayer(STOP_LAYER, STOPS_SOURCE).withFilter(Expression.not(hasCount)).withProperties(
                PropertyFactory.iconImage(Expression.get("icon")),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
            ).also { it.minZoom = MapDefaults.MIN_STOP_ZOOM.toFloat() },
        )
        // Ligne sélectionnée : anneaux à sa couleur, centre blanc, l'arrêt courant plus gros.
        val current = Expression.eq(Expression.get("current"), Expression.literal(true))
        style.addSource(GeoJsonSource(RING_SOURCE, FeatureCollection.fromFeatures(emptyList<Feature>())))
        style.addLayer(
            CircleLayer(RING_LAYER, RING_SOURCE).withProperties(
                PropertyFactory.circleColor("#FFFFFF"),
                PropertyFactory.circleRadius(Expression.switchCase(current, Expression.literal(9f), Expression.literal(4.5f))),
                PropertyFactory.circleStrokeWidth(Expression.switchCase(current, Expression.literal(5f), Expression.literal(3f))),
            ),
        )
        style.addSource(GeoJsonSource(LINE_BUBBLE_SOURCE, FeatureCollection.fromFeatures(emptyList<Feature>())))
        style.addLayer(
            SymbolLayer(LINE_BUBBLE_LAYER, LINE_BUBBLE_SOURCE).withProperties(
                PropertyFactory.iconImage(Expression.get("icon")),
                PropertyFactory.iconAnchor("top"),
                PropertyFactory.iconOffset(arrayOf(0f, 18f)),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
            ),
        )
        installBusLayers(context, style, palette, withText) // en dernier : au-dessus des tracés et des arrêts
    }

    /** Bus (C5) : disque plus grand que les arrêts à la couleur de la ligne, bord contrasté, pointe orientée selon le cap. */
    private fun installBusLayers(context: Context, style: Style, palette: StopPalette, withText: Boolean) {
        val empty = FeatureCollection.fromFeatures(emptyList<Feature>())
        style.addImage(MapMarkerImages.VEHICLE_BUS, MapMarkerImages.vehicle(context, tram = false))
        style.addImage(MapMarkerImages.VEHICLE_TRAM, MapMarkerImages.vehicle(context, tram = true))
        style.addImage(BUS_ARROW_IMAGE, busArrow(palette.busStroke))
        style.addSource(GeoJsonSource(BUS_SOURCE, empty))
        style.addLayer(
            SymbolLayer(BUS_ARROW_LAYER, BUS_SOURCE).withFilter(Expression.has("bearing")).withProperties(
                PropertyFactory.iconImage(BUS_ARROW_IMAGE),
                PropertyFactory.iconRotate(Expression.get("bearing")),
                PropertyFactory.iconRotationAlignment("map"),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
            ),
        )
        style.addLayer(
            CircleLayer(BUS_LAYER, BUS_SOURCE).withProperties(
                PropertyFactory.circleColor(Expression.toColor(Expression.get("color"))),
                PropertyFactory.circleRadius(13f),
                PropertyFactory.circleStrokeColor(palette.busStroke),
                PropertyFactory.circleStrokeWidth(3f),
            ),
        )
        style.addLayer(
            SymbolLayer(BUS_ICON_LAYER, BUS_SOURCE).withProperties(
                PropertyFactory.iconImage(Expression.get("icon")),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
            ),
        )
        style.addSource(GeoJsonSource(BUS_BUBBLE_SOURCE, empty))
        if (withText) {
            style.addLayer(
                SymbolLayer(BUS_BUBBLE_LAYER, BUS_BUBBLE_SOURCE).withProperties(
                    PropertyFactory.textField(Expression.get("text")),
                    PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                    PropertyFactory.textSize(13f),
                    PropertyFactory.textColor(palette.bubbleText),
                    PropertyFactory.textHaloColor(palette.bubbleHalo),
                    PropertyFactory.textHaloWidth(2.5f),
                    // Ancré par le bas : un libellé sur plusieurs lignes grandit vers le haut, sans couvrir le marqueur.
                    PropertyFactory.textAnchor("bottom"),
                    PropertyFactory.textOffset(arrayOf(0f, -1.8f)),
                    PropertyFactory.textAllowOverlap(true),
                    PropertyFactory.textIgnorePlacement(true),
                ),
            )
        }
    }

    /** Pointe triangulaire en haut d'une image carrée : tournée autour du centre, elle dépasse du disque du côté du cap. */
    private fun busArrow(color: String): Bitmap {
        val density = android.content.res.Resources.getSystem().displayMetrics.density
        val size = (44 * density).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val path = Path().apply {
            moveTo(size / 2f, 0f)
            lineTo(size / 2f + 8 * density, 11 * density)
            lineTo(size / 2f - 8 * density, 11 * density)
            close()
        }
        Canvas(bitmap).drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = android.graphics.Color.parseColor(color) })
        bitmap.density = (160 * density).toInt()
        return bitmap
    }

    /** Couches de l'itinéraire d'un trajet (C4), vides tant que la carte n'en montre pas. */
    private fun installTripLayers(style: Style, palette: StopPalette, withText: Boolean) {
        val empty = FeatureCollection.fromFeatures(emptyList<Feature>())
        style.addSource(GeoJsonSource(TRIP_LINES_SOURCE, empty))
        val dim = Expression.eq(Expression.get("dim"), Expression.literal(true))
        style.addLayer(
            LineLayer(TRIP_LINE_LAYER, TRIP_LINES_SOURCE).withFilter(Expression.eq(Expression.get("dashed"), Expression.literal(false))).withProperties(
                PropertyFactory.lineColor(Expression.toColor(Expression.get("color"))),
                PropertyFactory.lineWidth(Expression.switchCase(dim, Expression.literal(3f), Expression.literal(6f))),
                PropertyFactory.lineOpacity(Expression.switchCase(dim, Expression.literal(0.45f), Expression.literal(1f))),
                PropertyFactory.lineCap("round"),
                PropertyFactory.lineJoin("round"),
            ),
        )
        // Marche entre deux étapes : pointillé.
        style.addLayer(
            LineLayer(TRIP_WALK_LAYER, TRIP_LINES_SOURCE).withFilter(Expression.eq(Expression.get("dashed"), Expression.literal(true))).withProperties(
                PropertyFactory.lineColor(Expression.toColor(Expression.get("color"))),
                PropertyFactory.lineWidth(3f),
                PropertyFactory.lineDasharray(arrayOf(1.5f, 2f)),
            ),
        )
        style.addSource(GeoJsonSource(TRIP_MARKERS_SOURCE, empty))
        val board = Expression.eq(Expression.get("kind"), Expression.literal("board"))
        style.addLayer(
            CircleLayer(TRIP_MARKER_LAYER, TRIP_MARKERS_SOURCE).withProperties(
                // Montée : pastille pleine ; descente : pastille évidée cerclée de la couleur de la ligne.
                PropertyFactory.circleColor(Expression.switchCase(board, Expression.toColor(Expression.get("color")), Expression.color(android.graphics.Color.WHITE))),
                PropertyFactory.circleRadius(Expression.switchCase(dim, Expression.literal(6f), Expression.literal(9f))),
                PropertyFactory.circleStrokeColor(Expression.toColor(Expression.get("color"))),
                PropertyFactory.circleStrokeWidth(3f),
            ),
        )
        style.addSource(GeoJsonSource(TRIP_BUBBLE_SOURCE, empty))
        if (withText) {
            style.addLayer(
                SymbolLayer(TRIP_BUBBLE_LAYER, TRIP_BUBBLE_SOURCE).withProperties(
                    PropertyFactory.textField(Expression.get("text")),
                    PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                    PropertyFactory.textSize(13f),
                    PropertyFactory.textColor(palette.bubbleText),
                    PropertyFactory.textHaloColor(palette.bubbleHalo),
                    PropertyFactory.textHaloWidth(2.5f),
                    PropertyFactory.textOffset(arrayOf(0f, -1.8f)),
                    PropertyFactory.textAllowOverlap(true),
                ),
            )
        }
    }

    private fun handleTap(map: MapLibreMap, latLng: LatLng, density: Float, callbacks: MapSurfaceCallbacks) {
        val point: PointF = map.projection.toScreenLocation(latLng)
        // Zone de toucher de 48 dp autour du doigt.
        val half = 24f * density
        val area = RectF(point.x - half, point.y - half, point.x + half, point.y + half)
        // Bus ou arrêt / pastille d'étape : le plus proche du doigt ; un toucher ailleurs que sur un bus ferme sa bulle.
        fun distance(feature: Feature): Float? {
            val geometry = feature.geometry() as? Point ?: return null
            val screen = map.projection.toScreenLocation(LatLng(geometry.latitude(), geometry.longitude()))
            return kotlin.math.hypot(screen.x - point.x, screen.y - point.y)
        }
        val bus = map.queryRenderedFeatures(area, BUS_LAYER).minByOrNull { distance(it) ?: Float.MAX_VALUE }
        val other = map.queryRenderedFeatures(area, TRIP_MARKER_LAYER, SELECTED_LAYER, STOP_LAYER, RING_LAYER, CLUSTER_LAYER).mapNotNull(::distance).minOrNull()
        val busId = bus?.takeIf { busIsCloser(distance(it), other) }?.getStringProperty("id")
        callbacks.onBusTapped(busId)
        if (busId != null) return
        // Itinéraire d'un trajet : une pastille (ou un tracé) touchée met son étape en avant.
        val tripFeature = map.queryRenderedFeatures(area, TRIP_MARKER_LAYER, TRIP_LINE_LAYER).firstOrNull()
        if (tripFeature != null && tripFeature.hasProperty("step")) {
            callbacks.onTripStepTapped(tripFeature.getNumberProperty("step").toInt())
            return
        }
        val features = map.queryRenderedFeatures(area, SELECTED_LAYER, STOP_LAYER, RING_LAYER, CLUSTER_LAYER)
        val feature = nearestIndex(features.map(::distance))?.let(features::get) ?: return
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
        const val TRACES_SOURCE = "tram-traces"
        const val TRACES_LAYER = "tram-traces-line"
        const val RING_SOURCE = "line-stops"
        const val RING_LAYER = "line-stops-ring"
        const val LINE_BUBBLE_SOURCE = "line-bubble"
        const val LINE_BUBBLE_LAYER = "line-bubble-icon"
        const val BUS_ICON_LAYER = "bus-icon"
        const val ROUTE_SOURCE = "route"
        const val ROUTE_LAYER = "route-line"
        const val STOPS_SOURCE = "stops"
        const val CLUSTER_LAYER = "stops-cluster"
        const val CLUSTER_COUNT_LAYER = "stops-cluster-count"
        const val STOP_LAYER = "stops-circle"
        const val SELECTED_LAYER = "stops-selected"
        const val TRIP_LINES_SOURCE = "trip-lines"
        const val TRIP_LINE_LAYER = "trip-line"
        const val TRIP_WALK_LAYER = "trip-walk"
        const val TRIP_MARKERS_SOURCE = "trip-markers"
        const val TRIP_MARKER_LAYER = "trip-marker"
        const val TRIP_BUBBLE_SOURCE = "trip-bubble"
        const val TRIP_BUBBLE_LAYER = "trip-bubble-text"
        const val BUS_SOURCE = "buses"
        const val BUS_LAYER = "bus-circle"
        const val BUS_ARROW_LAYER = "bus-arrow"
        const val BUS_ARROW_IMAGE = "bus-arrow-image"
        const val BUS_BUBBLE_SOURCE = "bus-bubble"
        const val BUS_BUBBLE_LAYER = "bus-bubble-text"
        const val USER_SOURCE = "user"
        const val USER_LAYER = "user-dot"
        const val USER_ACCURACY_SOURCE = "user-accuracy"
        const val USER_ACCURACY_LAYER = "user-accuracy-fill"
        const val USER_BLUE = "#1A73E8"
        const val MIN_ACCURACY_RING_METERS = 15.0
        const val MAX_ACCURACY_RING_METERS = 3_000.0
        const val CAMERA_ANIMATION_MS = 500
        const val SAVED_STATE_KEY = "tbmieux_maplibre_view"
        const val STYLE_MAX_TRIES = 2
        const val STYLE_RETRY_DELAY_MS = 3_000L
        const val STYLE_PROBE_DELAY_MS = 60_000L
        const val STYLE_LOAD_TIMEOUT_MS = 20_000L

        private val styleClient: OkHttpClient by lazy { MapHttp.newClient() }

        /** Le JSON du style, ou `null` (cause notée dans [MapDiagnostics]). Requête hors du thread principal, interrompue avec la coroutine. */
        suspend fun fetchStyleOrNull(uri: String): String? = try {
            runInterruptible(Dispatchers.IO) { MapHttp.fetchText(styleClient, uri) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            MapDiagnostics.record("style : ${MapHttp.describe(e)}")
            null
        }

        @Volatile
        private var httpConfigured = false

        /** User-Agent propre sur toutes les requêtes de tuiles et de style (politique d'usage d'OpenFreeMap / OSM). */
        fun configureHttpOnce() {
            if (httpConfigured) return
            synchronized(this) {
                if (httpConfigured) return
                HttpRequestUtil.setOkHttpClient(MapHttp.newClient())
                httpConfigured = true
            }
        }
    }
}
