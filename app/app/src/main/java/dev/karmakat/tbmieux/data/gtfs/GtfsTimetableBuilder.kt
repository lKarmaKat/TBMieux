package dev.karmakat.tbmieux.data.gtfs

import dev.karmakat.tbmieux.domain.GtfsPattern
import dev.karmakat.tbmieux.domain.GtfsService
import dev.karmakat.tbmieux.domain.GtfsServiceDate
import dev.karmakat.tbmieux.domain.GtfsTimeProfile
import dev.karmakat.tbmieux.domain.GtfsTimetable
import dev.karmakat.tbmieux.domain.GtfsTripRow
import dev.karmakat.tbmieux.domain.gtfsLineRef
import dev.karmakat.tbmieux.domain.gtfsStopRef
import dev.karmakat.tbmieux.domain.weekdayBits

/**
 * Construit [GtfsTimetable] pendant la lecture en flux (C2). Mémoire bornée : `stop_times.txt` est lu ligne à ligne et n'est jamais
 * gardé ; seule la course en cours (quelques dizaines d'arrêts) est en mémoire, puis dédupliquée en séquence d'arrêts + profil de temps.
 * Les lignes de `stop_times.txt` d'une même course doivent être contiguës (c'est le cas du flux TBM) ; une course revue plus loin est ignorée.
 */
internal class GtfsTimetableBuilder {
    private class TripInfo(val routeId: String, val direction: String, val serviceId: String)

    private class Stored(val serviceId: String, val patternId: Int, val profileId: Int, val start: Int)

    private val tripInfo = HashMap<String, TripInfo>()
    private val serviceIds = LinkedHashMap<String, IntArray>() // serviceId -> [weekdays, start, end]
    private val exceptions = ArrayList<Triple<String, Int, Boolean>>()

    private val patternIndex = HashMap<String, Int>()
    private val patternRoute = ArrayList<Pair<String, String>>()
    private val patternStops = ArrayList<List<String>>()
    private val profileIndex = HashMap<String, Int>()
    private val profilePattern = ArrayList<Int>()
    private val profileBlobs = ArrayList<ByteArray>()
    private val stored = ArrayList<Stored>()
    private val done = HashSet<String>()

    /** Courses de `stop_times.txt` écartées (sans arrêt, sans heure exploitable, déjà vues ou absentes de `trips.txt`). */
    var skippedTrips = 0
        private set

    fun addTrip(tripId: String?, routeId: String, direction: String, serviceId: String?) {
        if (tripId == null || serviceId == null) return
        tripInfo[tripId] = TripInfo(routeId, direction, serviceId)
    }

    fun readCalendar(table: CsvTable) {
        val days = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
        if (!table.hasColumn("service_id")) throw GtfsFormatException("Colonnes manquantes dans calendar.txt : service_id")
        table.forEachRow { row ->
            val id = row["service_id"] ?: return@forEachRow
            val start = row["start_date"]?.toIntOrNull() ?: return@forEachRow
            val end = row["end_date"]?.toIntOrNull() ?: return@forEachRow
            serviceIds[id] = intArrayOf(weekdayBits(days.map { row[it] == "1" }), start, end)
        }
    }

    fun readCalendarDates(table: CsvTable) {
        if (!table.hasColumn("service_id") || !table.hasColumn("date") || !table.hasColumn("exception_type")) {
            throw GtfsFormatException("Colonnes manquantes dans calendar_dates.txt")
        }
        table.forEachRow { row ->
            val id = row["service_id"] ?: return@forEachRow
            val date = row["date"]?.toIntOrNull() ?: return@forEachRow
            val added = when (row["exception_type"]) {
                "1" -> true
                "2" -> false
                else -> return@forEachRow
            }
            exceptions += Triple(id, date, added)
        }
    }

    fun readStopTimes(table: CsvTable) {
        for (c in listOf("trip_id", "stop_id")) if (!table.hasColumn(c)) throw GtfsFormatException("Colonnes manquantes dans stop_times.txt : $c")
        if (!table.hasColumn("departure_time") && !table.hasColumn("arrival_time")) {
            throw GtfsFormatException("Colonnes manquantes dans stop_times.txt : departure_time")
        }
        val idx = table.indexes()
        val iTrip = idx.getValue("trip_id")
        val iStop = idx.getValue("stop_id")
        val iDep = idx["departure_time"] ?: -1
        val iArr = idx["arrival_time"] ?: -1
        val iSeq = idx["stop_sequence"] ?: -1

        var current: String? = null
        var skipCurrent = false
        val stops = ArrayList<String>(64)
        val times = ArrayList<Int>(64)
        val seqs = ArrayList<Int>(64)

        fun flush() {
            val id = current ?: return
            if (!skipCurrent) finishTrip(id, stops, times, seqs)
            stops.clear()
            times.clear()
            seqs.clear()
        }

        while (true) {
            val f = table.nextFields() ?: break
            val trip = f.getOrNull(iTrip)?.trim().orEmpty()
            val stop = f.getOrNull(iStop)?.trim().orEmpty()
            if (trip.isEmpty() || stop.isEmpty()) continue
            if (trip != current) {
                flush()
                current = trip
                skipCurrent = trip in done || trip !in tripInfo
                if (skipCurrent) skippedTrips++
            }
            if (skipCurrent) continue
            stops += stop
            seqs += f.getOrNull(iSeq)?.trim()?.toIntOrNull() ?: seqs.size
            val t = parseTime(f.getOrNull(iDep)) ?: parseTime(f.getOrNull(iArr)) ?: -1
            times += t
        }
        flush()
    }

    private fun finishTrip(tripId: String, stops: List<String>, times: List<Int>, seqs: List<Int>) {
        done += tripId
        if (stops.size < 2) {
            skippedTrips++
            return
        }
        var order = stops.indices.toList()
        if (seqs.zipWithNext().any { (a, b) -> b < a }) order = order.sortedBy { seqs[it] }
        val stopIds = order.map { stops[it] }
        val t = interpolate(order.map { times[it] }) ?: run {
            skippedTrips++
            return
        }
        val info = tripInfo.getValue(tripId)
        val start = t[0]
        val offsets = IntArray(t.size) { t[it] - start }
        val blob = TimeProfileCodec.encode(offsets)

        val patternKey = info.routeId + "\u0000" + info.direction + "\u0000" + stopIds.joinToString(",")
        val patternId = patternIndex.getOrPut(patternKey) {
            patternRoute += info.routeId to info.direction
            patternStops += stopIds
            patternStops.size - 1
        }
        val profileKey = patternId.toString() + ":" + String(blob, Charsets.ISO_8859_1)
        val profileId = profileIndex.getOrPut(profileKey) {
            profilePattern += patternId
            profileBlobs += blob
            profileBlobs.size - 1
        }
        stored += Stored(info.serviceId, patternId, profileId, start)
    }

    /** Heures manquantes (arrêts sans horaire) interpolées entre deux voisines connues ; `null` si le début ou la fin est inconnu. */
    private fun interpolate(times: List<Int>): IntArray? {
        if (times.first() < 0 || times.last() < 0) return null
        val out = IntArray(times.size)
        var prev = 0
        for (i in times.indices) {
            if (times[i] >= 0) {
                out[i] = times[i]
                val gap = i - prev
                if (gap > 1) for (k in 1 until gap) out[prev + k] = out[prev] + (out[i] - out[prev]) * k / gap
                prev = i
            }
        }
        // Jamais décroissant : une heure incohérente est ramenée à la précédente.
        for (i in 1 until out.size) if (out[i] < out[i - 1]) out[i] = out[i - 1]
        return out
    }

    fun build(stopName: (String) -> String?): GtfsTimetable {
        val allServices = LinkedHashMap<String, IntArray>(serviceIds)
        // Service défini seulement par calendar_dates.txt : aucun jour régulier, seulement des ajouts.
        exceptions.forEach { (id, _, _) -> allServices.getOrPut(id) { intArrayOf(0, 0, 0) } }
        val numOf = HashMap<String, Int>()
        val services = allServices.entries.mapIndexed { i, (id, v) ->
            numOf[id] = i
            GtfsService(id, v[0], v[1], v[2])
        }
        val serviceDates = exceptions.mapNotNull { (id, date, added) -> numOf[id]?.let { GtfsServiceDate(it, date, added) } }.distinct()
        val patterns = patternStops.mapIndexed { i, stopIds ->
            val (route, direction) = patternRoute[i]
            val last = stopIds.last()
            GtfsPattern(gtfsLineRef(route), direction, stopIds.map(::gtfsStopRef), stopName(last).orEmpty())
        }
        val profiles = profileBlobs.mapIndexed { i, blob -> GtfsTimeProfile(profilePattern[i], blob) }
        val trips = ArrayList<GtfsTripRow>(stored.size)
        for (s in stored) {
            val num = numOf[s.serviceId]
            if (num == null) {
                skippedTrips++
                continue
            }
            trips += GtfsTripRow(num, s.patternId, s.profileId, s.start)
        }
        return GtfsTimetable(services, serviceDates, patterns, profiles, trips, skippedTrips)
    }

    companion object {
        /** `HH:MM:SS` (heures jusqu'à 47 et plus) en secondes, `null` si vide ou invalide. */
        fun parseTime(text: String?): Int? {
            val s = text?.trim().orEmpty()
            if (s.isEmpty()) return null
            val p = s.split(':')
            if (p.size < 2) return null
            val h = p[0].toIntOrNull() ?: return null
            val m = p[1].toIntOrNull() ?: return null
            val sec = p.getOrNull(2)?.toIntOrNull() ?: 0
            if (h < 0 || m !in 0..59 || sec !in 0..59) return null
            return h * 3600 + m * 60 + sec
        }
    }
}
