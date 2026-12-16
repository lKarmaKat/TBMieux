package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.data.db.GtfsDao
import dev.karmakat.tbmieux.data.gtfs.TimeProfileCodec
import dev.karmakat.tbmieux.domain.CourseDetail
import dev.karmakat.tbmieux.domain.ParisZone
import dev.karmakat.tbmieux.domain.CourseStop
import dev.karmakat.tbmieux.domain.GtfsServiceDate
import dev.karmakat.tbmieux.domain.ScheduledPassage
import dev.karmakat.tbmieux.domain.ScheduleSource
import dev.karmakat.tbmieux.domain.activeServiceNums
import dev.karmakat.tbmieux.domain.GtfsService
import dev.karmakat.tbmieux.domain.toGtfsDate
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Horaires théoriques lus dans Room (forme compacte, voir `GtfsTimetable`). L'heure d'un passage = départ de la course + décalage de
 * l'arrêt dans son profil. Un service de nuit (heures ≥ 24:00) est rattaché à son jour de service : le 16, on affiche aussi les
 * courses du service du 15 dont l'heure dépasse minuit (25:10 devient 01:10 le 16), et on n'affiche pas les heures ≥ 24:00 du 16.
 * Les heures du service de la veille sont mesurées depuis « midi moins 12 h » (spécification GTFS), donc en durée écoulée : les nuits
 * de changement d'heure (29 mars et 25 octobre 2026) l'heure affichée est décalée d'une heure après le saut. Les heures du jour
 * lui-même (< 24:00) sont prises telles quelles (écart documenté, specs/09 §17).
 */
class GtfsTimetableRepository(
    private val dao: GtfsDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Vrai si les données stockées sont l'extrait embarqué (voir `GtfsRepository.source`). */
    private val isEmbedded: suspend () -> Boolean = { false },
    /** Fuseau des heures de service (le GTFS TBM est en heure de Bordeaux). */
    private val zone: ZoneId = ParisZone,
) : ScheduleSource {

    override suspend fun isAvailable(): Boolean = withContext(ioDispatcher) { dao.countTrips() > 0 }

    override suspend fun isPartial(): Boolean = isEmbedded()

    override suspend fun passagesOn(stopRef: String, lineRef: String, directionRef: String, date: LocalDate): List<ScheduledPassage> =
        withContext(ioDispatcher) {
            val services = dao.allServices().map { GtfsService(it.serviceId, it.weekdays, it.startDate, it.endDate) }
            val today = activeServiceNums(services, dao.serviceDatesOn(date.toGtfsDate()).map(::dateOf), date)
            val yesterday = activeServiceNums(services, dao.serviceDatesOn(date.minusDays(1).toGtfsDate()).map(::dateOf), date.minusDays(1))
            val rows = dao.tripsAt(stopRef, lineRef, directionRef, (today + yesterday).toList())
            if (rows.isEmpty()) return@withContext emptyList()
            val profiles = HashMap<Int, ByteArray>()
            rows.map { it.profileId }.distinct().chunked(500).forEach { chunk -> dao.profiles(chunk).forEach { profiles[it.profileId] = it.offsets } }
            val result = ArrayList<ScheduledPassage>()
            // Le décodage d'un profil est refait par course : au plus quelques centaines par jour et par couple.
            val decoded = HashMap<Pair<Int, Int>, IntArray>()
            for (row in rows) {
                val blob = profiles[row.profileId] ?: continue
                val offsets = decoded.getOrPut(row.profileId to row.stopIndex + 1) { TimeProfileCodec.decode(blob, row.stopIndex + 1) }
                val seconds = row.startSeconds + offsets[row.stopIndex]
                if (row.serviceNum in today && seconds < DAY_SECONDS) {
                    result += ScheduledPassage(row.tripNum.toLong(), row.stopIndex, seconds, row.terminus)
                }
                if (row.serviceNum in yesterday && seconds >= DAY_SECONDS) {
                    // Heure de service de la veille : « midi moins 12 h » du jour de service + durée écoulée (jours de 23 h ou 25 h).
                    val wall = serviceOrigin(date.minusDays(1)).plusSeconds(seconds.toLong())
                    if (wall.toLocalDate() == date) {
                        result += ScheduledPassage(row.tripNum.toLong(), row.stopIndex, wall.toLocalTime().toSecondOfDay(), row.terminus)
                    }
                }
            }
            // Un service actif les deux jours (semaine) peut produire deux lignes pour une même course : une seule par heure et course.
            result.distinctBy { it.tripId to it.secondsOfDay }.sortedWith(compareBy({ it.secondsOfDay }, { it.tripId }))
        }

    override suspend fun course(tripId: Long, boardingStopIndex: Int?): CourseDetail? = withContext(ioDispatcher) {
        val trip = dao.trip(tripId.toInt()) ?: return@withContext null
        val pattern = dao.pattern(trip.patternId) ?: return@withContext null
        val profile = dao.profiles(listOf(trip.profileId)).firstOrNull() ?: return@withContext null
        val stops = dao.patternStops(trip.patternId)
        val offsets = TimeProfileCodec.decode(profile.offsets, stops.size)
        CourseDetail(
            tripId = tripId,
            lineRef = pattern.lineRef,
            directionRef = pattern.directionRef,
            stops = stops.map { CourseStop(it.stopRef, it.name ?: it.stopRef, trip.startSeconds + offsets[it.idx], it.latitude, it.longitude) },
            boardingIndex = boardingStopIndex?.takeIf { it in stops.indices },
        )
    }

    override suspend fun stopSequences(lineRef: String, directionRef: String): List<List<String>> = withContext(ioDispatcher) {
        dao.stopSequencesOf(lineRef, directionRef).groupBy({ it.patternId }, { it.stopRef }).values.toList()
    }

    /** Origine des heures de service (GTFS) : midi moins 12 h du jour, soit minuit sauf les jours de changement d'heure. */
    private fun serviceOrigin(serviceDate: LocalDate): ZonedDateTime = serviceDate.atTime(LocalTime.NOON).atZone(zone).minusHours(12)

    private fun dateOf(row: dev.karmakat.tbmieux.data.db.GtfsServiceDateEntity) = GtfsServiceDate(row.serviceNum, row.date, row.added)

    private companion object {
        const val DAY_SECONDS = 86_400
    }
}
