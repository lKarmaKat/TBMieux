package dev.karmakat.tbmieux.testutil

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.GtfsLookup
import dev.karmakat.tbmieux.domain.LastStopStore
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.domain.LocationProvider
import dev.karmakat.tbmieux.domain.LocationResult
import dev.karmakat.tbmieux.domain.MapStop
import dev.karmakat.tbmieux.domain.RouteColors
import dev.karmakat.tbmieux.domain.Wheelchair
import dev.karmakat.tbmieux.ui.map.MapSurface
import dev.karmakat.tbmieux.ui.map.MapSurfaceCallbacks
import dev.karmakat.tbmieux.ui.map.MapSurfaceModel
import dev.karmakat.tbmieux.domain.CourseDetail
import dev.karmakat.tbmieux.domain.CourseStop
import dev.karmakat.tbmieux.domain.ScheduleSource
import dev.karmakat.tbmieux.domain.ScheduledPassage
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** GTFS en mémoire pour les tests de la carte (aucune base, aucun réseau). */
class FakeGtfs(
    var colors: Map<String, RouteColors> = emptyMap(),
    var shapes: Map<Pair<String, String>, List<GeoPoint>> = emptyMap(),
    var headsigns: Map<Pair<String, String>, String> = emptyMap(),
    var wheelchairs: Map<String, Wheelchair> = emptyMap(),
) : GtfsLookup {
    override suspend fun routeColors() = colors
    /** Si posée, la lecture d'un tracé échoue. */
    var shapeError: Exception? = null

    override suspend fun shape(lineRef: String, directionRef: String): List<GeoPoint> {
        shapeError?.let { throw it }
        return shapes[lineRef to directionRef].orEmpty()
    }
    override suspend fun headsign(lineRef: String, directionRef: String) = headsigns[lineRef to directionRef]
    override suspend fun wheelchair(stopPointRef: String) = wheelchairs[stopPointRef] ?: Wheelchair.Unknown
}

/** Horaires théoriques en mémoire (aucune base) : passages par couple et jour, courses par identifiant. */
class FakeSchedule(
    var available: Boolean = true,
    /** Clé : ligne, sens, jour. */
    var passages: Map<Triple<String, String, LocalDate>, List<ScheduledPassage>> = emptyMap(),
    var courses: Map<Long, CourseDetail> = emptyMap(),
    /** Séquences d'arrêts par (ligne, sens) : ordre des arrêts des courses (C4). */
    var sequences: Map<Pair<String, String>, List<List<String>>> = emptyMap(),
) : ScheduleSource {
    var passagesError: Exception? = null
    var courseError: Exception? = null

    /** Demandes reçues : arrêt, ligne, sens, jour. */
    val requests = mutableListOf<List<Any>>()

    /** Si posé, `passagesOn` attend (résultat tardif d'un ancien couple ou d'un ancien jour). */
    var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    override suspend fun isAvailable() = available

    /** Seul l'extrait embarqué est stocké. */
    var partial: Boolean = false

    override suspend fun isPartial() = partial

    override suspend fun passagesOn(stopRef: String, lineRef: String, directionRef: String, date: LocalDate): List<ScheduledPassage> {
        requests += listOf(stopRef, lineRef, directionRef, date)
        gate?.await()
        passagesError?.let { throw it }
        return passages[Triple(lineRef, directionRef, date)].orEmpty()
    }

    var sequencesError: Exception? = null

    override suspend fun stopSequences(lineRef: String, directionRef: String): List<List<String>> {
        sequencesError?.let { throw it }
        return sequences[lineRef to directionRef].orEmpty()
    }

    override suspend fun course(tripId: Long, boardingStopIndex: Int?): CourseDetail? {
        courseError?.let { throw it }
        return courses[tripId]?.copy(boardingIndex = boardingStopIndex)
    }
}

class FakeLastStopStore(var value: String? = null) : LastStopStore {
    override suspend fun get() = value
    override suspend fun set(stopPointRef: String) {
        value = stopPointRef
    }
}

/**
 * Vue de carte de remplacement : liste cliquable des arrêts (touchers → `onStopTapped`), et l'état reçu en texte (arrêt sélectionné,
 * tracé, caméra) que les tests lisent. MapLibre natif ne tourne pas sous Robolectric.
 */
class FakeMapSurface : MapSurface {
    @Volatile
    var lastModel: MapSurfaceModel? = null

    @Volatile
    var callbacks: MapSurfaceCallbacks? = null

    @Composable
    override fun Content(model: MapSurfaceModel, callbacks: MapSurfaceCallbacks, modifier: Modifier) {
        lastModel = model
        this.callbacks = callbacks
        Column(modifier) {
            Text(
                "selected=${model.selectedStopRef}",
                Modifier.testTag("fake_map_selected"),
            )
            Text(
                model.route?.let { "route=${it.key.lineRef}/${it.key.directionRef}/${it.points.size}" } ?: "route=none",
                Modifier.testTag("fake_map_route"),
            )
            Text(
                model.trip?.let { t ->
                    "trip=${t.itineraryIndex}:segments=${t.segments.size}:markers=${t.markers.size}:selected=${t.selectedStep}:dashed=${t.segments.count { it.dashed }}"
                } ?: "trip=none",
                Modifier.testTag("fake_map_trip"),
            )
            Text("bubble=${model.tripBubbleText}", Modifier.testTag("fake_map_bubble"))
            model.trip?.markers?.forEach { marker ->
                Text(
                    "marqueur ${marker.stepIndex} ${marker.kind}",
                    Modifier.testTag("fake_map_marker_${marker.stepIndex}_${marker.kind}").defaultMinSize(minHeight = 48.dp).clickable { callbacks.onTripStepTapped(marker.stepIndex) },
                )
            }
            Text("camera=${model.camera.id}:${model.camera.target.latitude},${model.camera.target.longitude}@${model.camera.zoom}", Modifier.testTag("fake_map_camera"))
            Text("padding=${model.camera.padding.topDp}:${model.camera.padding.bottomDp}", Modifier.testTag("fake_map_padding"))
            Text("dark=${model.dark}", Modifier.testTag("fake_map_dark"))
            Text(
                model.userPosition?.let { "user=${it.point.latitude},${it.point.longitude}±${it.accuracyMeters}" } ?: "user=none",
                Modifier.testTag("fake_map_user"),
            )
            Text("buses=${model.buses.size}", Modifier.testTag("fake_map_buses"))
            Text("bus_bubble=${model.busBubble?.text}", Modifier.testTag("fake_map_bus_bubble"))
            Text("hors bus", Modifier.testTag("fake_map_empty").clickable { callbacks.onBusTapped(null) })
            model.buses.forEach { bus ->
                Text(
                    "bus ${bus.id} ${bus.point.latitude},${bus.point.longitude}",
                    Modifier.testTag("fake_map_bus_${bus.id}").defaultMinSize(minHeight = 48.dp).clickable { callbacks.onBusTapped(bus.id) },
                )
            }
            model.line?.rings?.forEach { ring ->
                Text(
                    "anneau ${ring.ref}",
                    Modifier.testTag("fake_map_ring_${ring.ref}").defaultMinSize(minHeight = 48.dp).clickable { callbacks.onStopTapped(ring.ref) },
                )
            }
            model.stops.forEach { stop ->
                Text(
                    "pastille ${stop.stopPointRef}",
                    Modifier.testTag("fake_map_stop_${stop.stopPointRef}").defaultMinSize(minHeight = 48.dp).clickable { callbacks.onStopTapped(stop.stopPointRef) },
                )
            }
        }
    }
}

/** Position ponctuelle de test : résultat réglable, nombre d'appels, attente optionnelle (porte) et annulation observable. */
class FakeLocationProvider(var result: LocationResult = LocationResult.Unavailable) : LocationProvider {
    var calls = 0
        private set

    /** Si posée, `currentLocation` attend (la demande reste « en cours »). */
    var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    var error: Exception? = null

    /** Vrai si une demande en cours a été annulée. */
    @Volatile
    var cancelled = false
        private set

    override suspend fun currentLocation(): LocationResult {
        calls++
        try {
            gate?.await()
        } catch (e: kotlinx.coroutines.CancellationException) {
            cancelled = true
            throw e
        }
        error?.let { throw it }
        return result
    }
}

/** Jeu d'arrêts, de passages et de tracés partagé par les tests de la carte. */
object MapScenario {
    val now: Instant = Instant.parse("2026-12-15T12:00:00Z")

    val l1 = LineSummary("bordeaux:Line:01:LOC", "1")
    val l34 = LineSummary("bordeaux:Line:34:LOC", "34")
    val l59 = LineSummary("bordeaux:Line:59:LOC", "A")

    /** Manège (2 lignes), Quinconces (tram), un quai homonyme et un arrêt éloigné. */
    val manege = MapStop("bordeaux:StopPoint:BP:100:LOC", "bordeaux:StopPoint:BP:BMANEGE:LOC", "Manège", 44.8400, -0.6400, listOf(l1, l34))
    val manege2 = MapStop("bordeaux:StopPoint:BP:101:LOC", "bordeaux:StopPoint:BP:BMANEGE:LOC", "Manège", 44.8401, -0.6402, listOf(l1))
    val quinconces = MapStop("bordeaux:StopPoint:BP:200:LOC", "bordeaux:StopPoint:BP:TQUINC:LOC", "Quinconces", 44.8450, -0.5740, listOf(l59))
    val lointain = MapStop("bordeaux:StopPoint:BP:300:LOC", null, "Arcachon", 44.6600, -1.1700, listOf(l34))
    val stops = listOf(manege, manege2, quinconces, lointain)

    val shapeL1Dir0 = listOf(GeoPoint(44.84, -0.64), GeoPoint(44.85, -0.63), GeoPoint(44.86, -0.62))
    val shapeL34Dir1 = listOf(GeoPoint(44.84, -0.64), GeoPoint(44.83, -0.65))

    fun gtfs() = FakeGtfs(
        colors = mapOf(l1.lineRef to RouteColors("00B1EB", "FFFFFF"), l34.lineRef to RouteColors("76B82A", "FFFFFF")),
        shapes = mapOf((l1.lineRef to "0") to shapeL1Dir0, (l34.lineRef to "1") to shapeL34Dir1),
        headsigns = mapOf((l34.lineRef to "0") to "TALENCE PEIXOTTO", (l34.lineRef to "1") to "PESSAC FRANCE ALOUETTE"),
        wheelchairs = mapOf(manege.stopPointRef to Wheelchair.Accessible),
    )

    fun departure(line: LineSummary, direction: String, name: String?, minutes: Long, journey: String = "j-${line.code}-$direction-$minutes") =
        Departure(line.lineRef, direction, name, journey, now.plus(Duration.ofMinutes(minutes)), now.plus(Duration.ofMinutes(minutes)))

    /** Passages : ligne 1 dans les deux sens, ligne 34 seulement sens 1 (donc le sens 0 de la 34 n'est pas desservi ici). */
    fun batch(stop: String = manege.stopPointRef) = DepartureBatch(
        stopPointRef = stop,
        responseAt = now,
        departures = listOf(
            departure(l1, "0", "MERIGNAC BEAUDESERT", 4),
            departure(l1, "0", "MERIGNAC BEAUDESERT", 12),
            departure(l1, "1", "ARTIGUES BLANCHERIE", 7),
            departure(l34, "1", "PESSAC FRANCE ALOUETTE", 9),
        ),
    )

    /** Mardi 15 décembre 2026 (jour de `now`, 13:00 à Paris) : la 1 sens 0 passe à 12:25, 12:55, 13:04, 13:34 et 14:05. */
    val day: LocalDate = LocalDate.of(2026, 12, 15)

    fun passage(tripId: Long, hour: Int, minute: Int, terminus: String = "Beaudésert", stopIndex: Int = 1) =
        ScheduledPassage(tripId, stopIndex, hour * 3600 + minute * 60, terminus)

    val dayPassages = listOf(passage(1, 12, 25), passage(2, 12, 55), passage(3, 13, 4), passage(4, 13, 34), passage(5, 14, 5))

    /** Course 3 (13:04 au Manège) : quatre arrêts, dont le Manège en second. */
    val course3 = CourseDetail(
        tripId = 3,
        lineRef = l1.lineRef,
        directionRef = "0",
        stops = listOf(
            CourseStop("bordeaux:StopPoint:BP:90:LOC", "Mérignac Centre", 13 * 3600 + 1 * 60, 44.83, -0.65),
            CourseStop(manege.stopPointRef, "Manège", 13 * 3600 + 4 * 60, 44.84, -0.64),
            CourseStop("bordeaux:StopPoint:BP:91:LOC", "Les Pins", 13 * 3600 + 9 * 60, 44.85, -0.63),
            CourseStop("bordeaux:StopPoint:BP:92:LOC", "Beaudésert", 25 * 3600 + 10 * 60, 44.86, -0.62),
        ),
        boardingIndex = 1,
    )

    fun schedule() = FakeSchedule(
        passages = mapOf(
            Triple(l1.lineRef, "0", day) to dayPassages,
            Triple(l1.lineRef, "0", day.plusDays(1)) to listOf(passage(11, 5, 0), passage(12, 5, 30), passage(13, 6, 10)),
            Triple(l1.lineRef, "1", day) to listOf(passage(21, 13, 20, "Artigues Blancherie")),
            Triple(l34.lineRef, "1", day) to listOf(passage(31, 13, 15, "Pessac France Alouette")),
        ),
        courses = mapOf(3L to course3),
    )

    fun catalog(): FakeStopCatalog = FakeStopCatalog(
        groups = listOf(
            dev.karmakat.tbmieux.domain.StopGroup("Manège", "manege", listOf("bordeaux:StopPoint:BP:BMANEGE:LOC"), listOf(l1, l34)),
            dev.karmakat.tbmieux.domain.StopGroup("Quinconces", "quinconces", listOf("bordeaux:StopPoint:BP:TQUINC:LOC"), listOf(l59)),
        ),
        stopPoints = mapOf(
            listOf("bordeaux:StopPoint:BP:BMANEGE:LOC") to listOf(
                dev.karmakat.tbmieux.domain.StopPointChoice(manege.stopPointRef, "Manège", manege.lines),
                dev.karmakat.tbmieux.domain.StopPointChoice(manege2.stopPointRef, "Manège", manege2.lines),
            ),
            listOf("bordeaux:StopPoint:BP:TQUINC:LOC") to listOf(dev.karmakat.tbmieux.domain.StopPointChoice(quinconces.stopPointRef, "Quinconces", quinconces.lines)),
        ),
    ).also { it.mapStopList = stops }
}

/** Onglet « Dans la zone » ouvert sur une zone qui couvre tout le scénario (les tests de chargement des passages passent par lui). */
fun dev.karmakat.tbmieux.ui.map.MapViewModel.showWholeZone() {
    setNearbyTab(dev.karmakat.tbmieux.domain.NearbyTab.Zone)
    onVisibleBounds(dev.karmakat.tbmieux.domain.GeoBounds(south = -80.0, west = -179.0, north = 80.0, east = 179.0))
}
