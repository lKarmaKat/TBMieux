package dev.karmakat.tbmieux.data.gtfs

import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.GtfsData
import dev.karmakat.tbmieux.domain.GtfsLineShape
import dev.karmakat.tbmieux.domain.GtfsRoute
import dev.karmakat.tbmieux.domain.GtfsStop
import dev.karmakat.tbmieux.domain.Wheelchair
import dev.karmakat.tbmieux.domain.gtfsLineRef
import dev.karmakat.tbmieux.domain.gtfsStopRef
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/** GTFS illisible, incomplet ou invalide : jamais écrit en base (le cache existant est conservé). */
class GtfsFormatException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Accès aux fichiers d'un GTFS (zip téléchargé, dossier d'exemple, assets). */
fun interface GtfsFiles {
    /** Flux du fichier [name] (ex. `stops.txt`), `null` s'il n'existe pas. L'appelant ferme le flux. */
    fun open(name: String): InputStream?
}

/**
 * Lecture du GTFS statique TBM en flux : `stops.txt`, `routes.txt`, `shapes.txt`, `trips.txt` (C1) puis, depuis C2, `calendar.txt`,
 * `calendar_dates.txt` et `stop_times.txt` (200 Mo décompressés, lu ligne à ligne et réduit en séquences d'arrêts + profils de temps
 * par [GtfsTimetableBuilder] : mémoire bornée). `stop_times.txt` doit venir APRÈS `trips.txt` dans une lecture séquentielle du zip
 * (c'est le cas du flux TBM) ; [parseZipFile] lit l'archive téléchargée en accès direct et n'a pas cette contrainte.
 *
 * - Les tracés sont simplifiés (Douglas-Peucker, [toleranceMeters]) puis stockés en blob compact ([PolylineCodec]) ; **un seul tracé
 *   par couple ligne + sens** : la forme (`shape_id`) la plus fréquente parmi les courses (égalité : plus petit identifiant).
 * - Terminus d'un couple : `trip_headsign` le plus fréquent.
 * - Lignes ou champs invalides (coordonnées absentes ou hors plage, identifiant vide...) : écartés et comptés, jamais d'exception.
 */
class GtfsParser(private val toleranceMeters: Double = DEFAULT_TOLERANCE_METERS) {

    /**
     * Lit les fichiers (accès direct : l'ordre importe peu). `calendar.txt` et `calendar_dates.txt` sont facultatifs, au moins un des
     * deux est nécessaire pour qu'il y ait des horaires. @throws GtfsFormatException fichier requis manquant ou sans en-tête.
     */
    fun parse(files: GtfsFiles): GtfsData {
        val acc = Accumulator()
        // `trips.txt` avant `stop_times.txt` : les courses doivent être connues (ligne, sens, service).
        for (name in READ_ORDER) {
            val stream = files.open(name)
            if (stream == null) {
                if (name in REQUIRED) throw GtfsFormatException("Fichier manquant dans le GTFS : $name")
                continue
            }
            stream.use { acc.read(name, it) }
        }
        return acc.build()
    }

    /** Lit l'archive téléchargée (fichier local) en accès direct : aucune contrainte d'ordre, rien n'est décompressé en entier sur disque. */
    fun parseZipFile(file: File): GtfsData {
        try {
            ZipFile(file).use { zip ->
                val entries = zip.entries().asSequence().filter { !it.isDirectory }.associateBy { it.name.substringAfterLast('/').lowercase() }
                return parse(GtfsFiles { name -> entries[name]?.let(zip::getInputStream) })
            }
        } catch (e: ZipException) {
            throw GtfsFormatException("Archive GTFS illisible : ${e.message}", e)
        }
    }

    /**
     * Lit un zip en un seul passage (le flux n'est pas relu) : les fichiers sont traités dans l'ordre du zip, les autres sont
     * ignorés. `stop_times.txt` doit suivre `trips.txt` (flux TBM) ; sinon le GTFS est refusé.
     */
    fun parseZip(stream: InputStream): GtfsData {
        val acc = Accumulator()
        val seen = HashSet<String>()
        try {
            val zip = ZipInputStream(BufferedInputStream(stream, 64 * 1024))
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val name = entry.name.substringAfterLast('/').lowercase()
                if (name !in READ_ORDER) continue
                if (name == "stop_times.txt" && "trips.txt" !in seen) {
                    throw GtfsFormatException("stop_times.txt avant trips.txt : lecture séquentielle impossible")
                }
                seen += name
                acc.read(name, NonClosing(zip))
            }
        } catch (e: ZipException) {
            throw GtfsFormatException("Archive GTFS illisible : ${e.message}", e)
        }
        val missing = REQUIRED - seen
        if (missing.isNotEmpty()) throw GtfsFormatException("Fichiers manquants dans le GTFS : ${missing.sorted().joinToString()}")
        return acc.build()
    }

    private class NonClosing(stream: InputStream) : FilterInputStream(stream) {
        override fun close() = Unit
    }

    private inner class Accumulator {
        private val routes = LinkedHashMap<String, GtfsRoute>()
        private val stops = ArrayList<GtfsStop>()
        private val shapePoints = HashMap<String, PointBuffer>()
        private val shapeCounts = HashMap<Triple<String, String, String>, Int>()
        private val headsignCounts = HashMap<Pair<String, String>, HashMap<String, Int>>()
        private val knownPairs = LinkedHashSet<Pair<String, String>>()
        private val timetable = GtfsTimetableBuilder()

        fun read(name: String, stream: InputStream) {
            val table = CsvTable.open(stream) ?: throw GtfsFormatException("Fichier vide ou sans en-tête : $name")
            when (name) {
                "stops.txt" -> readStops(table)
                "routes.txt" -> readRoutes(table)
                "shapes.txt" -> readShapes(table)
                "trips.txt" -> readTrips(table)
                "calendar.txt" -> timetable.readCalendar(table)
                "calendar_dates.txt" -> timetable.readCalendarDates(table)
                "stop_times.txt" -> timetable.readStopTimes(table)
            }
        }

        private fun readStops(table: CsvTable) {
            requireColumns("stops.txt", table, "stop_id", "stop_lat", "stop_lon")
            val raw = ArrayList<GtfsStop>()
            table.forEachRow { row ->
                val id = row["stop_id"] ?: return@forEachRow
                val lat = row["stop_lat"]?.toDoubleOrNull()
                val lon = row["stop_lon"]?.toDoubleOrNull()
                if (lat == null || lon == null || !validCoordinates(lat, lon)) return@forEachRow
                val type = row["location_type"]?.toIntOrNull() ?: 0
                // 2 = entrée, 3 = nœud, 4 = zone d'embarquement : ni quai ni zone d'arrêts, sans intérêt pour la carte.
                if (type != 0 && type != 1) return@forEachRow
                raw += GtfsStop(
                    stopRef = gtfsStopRef(id),
                    parentRef = row["parent_station"]?.let(::gtfsStopRef).takeIf { type == 0 },
                    name = row["stop_name"] ?: id,
                    latitude = lat,
                    longitude = lon,
                    locationType = type,
                    wheelchair = Wheelchair.of(row["wheelchair_boarding"]?.toIntOrNull() ?: 0),
                )
            }
            // Spécification GTFS : un quai sans information d'accessibilité hérite de sa zone.
            val areaChair = raw.filter { it.locationType == 1 }.associate { it.stopRef to it.wheelchair }
            raw.mapTo(stops) { s ->
                if (s.locationType == 0 && s.wheelchair == Wheelchair.Unknown) {
                    s.copy(wheelchair = areaChair[s.parentRef] ?: Wheelchair.Unknown)
                } else {
                    s
                }
            }
        }

        private fun readRoutes(table: CsvTable) {
            requireColumns("routes.txt", table, "route_id")
            table.forEachRow { row ->
                val id = row["route_id"] ?: return@forEachRow
                val ref = gtfsLineRef(id)
                routes[ref] = GtfsRoute(
                    lineRef = ref,
                    routeId = id,
                    shortName = row["route_short_name"] ?: row["route_long_name"] ?: id,
                    colorHex = row["route_color"].asHexColor(),
                    textColorHex = row["route_text_color"].asHexColor(),
                    routeType = row["route_type"]?.toIntOrNull() ?: 3,
                )
            }
        }

        private fun readShapes(table: CsvTable) {
            requireColumns("shapes.txt", table, "shape_id", "shape_pt_lat", "shape_pt_lon")
            var seq = 0
            table.forEachRow { row ->
                val id = row["shape_id"] ?: return@forEachRow
                val lat = row["shape_pt_lat"]?.toDoubleOrNull() ?: return@forEachRow
                val lon = row["shape_pt_lon"]?.toDoubleOrNull() ?: return@forEachRow
                if (!validCoordinates(lat, lon)) return@forEachRow
                // Sans `shape_pt_sequence`, l'ordre du fichier fait foi.
                val order = row["shape_pt_sequence"]?.toIntOrNull() ?: seq
                seq++
                shapePoints.getOrPut(id) { PointBuffer() }.add(order, lat, lon)
            }
        }

        private fun readTrips(table: CsvTable) {
            requireColumns("trips.txt", table, "route_id")
            table.forEachRow { row ->
                val routeId = row["route_id"] ?: return@forEachRow
                // `direction_id` est facultatif dans le GTFS : une course sans sens est du sens 0 (jamais écartée).
                val direction = row["direction_id"] ?: "0"
                timetable.addTrip(row["trip_id"], routeId, direction, row["service_id"])
                val pair = routeId to direction
                knownPairs += pair
                row["trip_headsign"]?.let { headsignCounts.getOrPut(pair) { HashMap() }.merge(it, 1, Int::plus) }
                row["shape_id"]?.let { shapeCounts.merge(Triple(routeId, direction, it), 1, Int::plus) }
            }
        }

        fun build(): GtfsData {
            val shapes = ArrayList<GtfsLineShape>()
            val byPair = shapeCounts.entries.groupBy({ it.key.first to it.key.second }, { it.key.third to it.value })
            for (pair in knownPairs) {
                val (routeId, direction) = pair
                val lineRef = gtfsLineRef(routeId)
                if (lineRef !in routes) continue
                val chosen = byPair[pair].orEmpty()
                    .filter { (shapeId, _) -> (shapePoints[shapeId]?.size ?: 0) >= 2 }
                    .sortedWith(compareBy({ -it.second }, { it.first }))
                    .firstOrNull()
                val points = chosen?.let { shapePoints.getValue(it.first).sorted() }
                    ?.let { DouglasPeucker.simplify(it, toleranceMeters) }
                    .orEmpty()
                val headsign = headsignCounts[pair]?.entries?.sortedWith(compareBy({ -it.value }, { it.key }))?.firstOrNull()?.key
                shapes += GtfsLineShape(
                    lineRef = lineRef,
                    directionRef = direction,
                    headsign = headsign,
                    polyline = if (points.size >= 2) PolylineCodec.encode(points) else ByteArray(0),
                    pointCount = if (points.size >= 2) points.size else 0,
                )
            }
            val distinctStops = stops.distinctBy { it.stopRef }
            val names = distinctStops.associate { it.stopRef to it.name }
            return GtfsData(routes.values.toList(), distinctStops, shapes, timetable.build { stopId -> names[gtfsStopRef(stopId)] })
        }

        private fun requireColumns(file: String, table: CsvTable, vararg names: String) {
            val missing = names.filterNot(table::hasColumn)
            if (missing.isNotEmpty()) throw GtfsFormatException("Colonnes manquantes dans $file : ${missing.joinToString()}")
        }
    }

    /** Points d'un tracé accumulés dans des tableaux primitifs (440 000 points au total : pas un objet par point). */
    private class PointBuffer {
        private var seqs = IntArray(64)
        private var lats = DoubleArray(64)
        private var lons = DoubleArray(64)
        var size = 0
            private set

        fun add(seq: Int, lat: Double, lon: Double) {
            if (size == seqs.size) {
                seqs = seqs.copyOf(size * 2)
                lats = lats.copyOf(size * 2)
                lons = lons.copyOf(size * 2)
            }
            seqs[size] = seq
            lats[size] = lat
            lons[size] = lon
            size++
        }

        fun sorted(): List<GeoPoint> =
            (0 until size).sortedBy { seqs[it] }.map { GeoPoint(lats[it], lons[it]) }
    }

    companion object {
        /** Tolérance de simplification des tracés (specs/09 : ~10 m, invisible à l'échelle de la carte). */
        const val DEFAULT_TOLERANCE_METERS = 10.0

        private val REQUIRED = setOf("stops.txt", "routes.txt", "shapes.txt", "trips.txt", "stop_times.txt")
        private val READ_ORDER = listOf("stops.txt", "routes.txt", "shapes.txt", "calendar.txt", "calendar_dates.txt", "trips.txt", "stop_times.txt")

        private fun validCoordinates(lat: Double, lon: Double): Boolean =
            lat in -90.0..90.0 && lon in -180.0..180.0 && !(lat == 0.0 && lon == 0.0)

        private fun String?.asHexColor(): String? = this?.removePrefix("#")?.takeIf { it.length == 6 && it.all { c -> c.isDigit() || c in 'a'..'f' || c in 'A'..'F' } }?.uppercase()

        /** Validation avant remplacement : un GTFS vide ou sans tracé n'est jamais écrit. */
        fun validate(data: GtfsData) {
            if (data.routes.isEmpty()) throw GtfsFormatException("GTFS sans ligne")
            if (data.stops.none { it.locationType == 0 }) throw GtfsFormatException("GTFS sans arrêt")
            if (data.tracedShapeCount == 0) throw GtfsFormatException("GTFS sans tracé")
            if (data.timetable.isEmpty) throw GtfsFormatException("GTFS sans horaires")
        }
    }
}
