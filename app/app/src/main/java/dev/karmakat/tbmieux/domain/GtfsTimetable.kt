package dev.karmakat.tbmieux.domain

import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Horaires théoriques du GTFS statique sous forme **compacte** (C2) : `stop_times.txt` pèse 200 Mo décompressé (2,6 millions de
 * lignes) mais seulement ~500 séquences d'arrêts distinctes et ~12 000 profils de temps. On stocke donc :
 * - des **séquences d'arrêts** ([GtfsPattern]) : ligne, sens, liste ordonnée des quais ;
 * - des **profils de temps** ([GtfsTimeProfile]) : décalages en secondes depuis le départ du premier arrêt, un par arrêt ;
 * - des **courses** ([GtfsTripRow]) : service, séquence, profil et heure de départ du premier arrêt.
 * L'heure d'un passage à l'arrêt d'indice i = départ de la course + décalage[i] (peut dépasser 24 h : service de la veille).
 * Les identifiants (`serviceNum`, `patternId`, `profileId`) sont les positions dans les listes de [GtfsTimetable].
 */
data class GtfsService(
    val serviceId: String,
    /** Jours de la semaine desservis : bit 0 = lundi ... bit 6 = dimanche. */
    val weekdays: Int,
    /** Début et fin de validité, `yyyyMMdd` (inclus) ; 0 si inconnus (service défini seulement par `calendar_dates.txt`). */
    val startDate: Int,
    val endDate: Int,
)

/** Exception de calendrier (`calendar_dates.txt`) : service ajouté (`added`) ou retiré ce jour-là. */
data class GtfsServiceDate(val serviceNum: Int, val date: Int, val added: Boolean)

class GtfsPattern(
    val lineRef: String,
    val directionRef: String,
    /** Quais dans l'ordre de la course (`gtfsStopRef`). */
    val stopRefs: List<String>,
    /** Nom du dernier arrêt (terminus affiché dans la liste des horaires) ; vide si inconnu. */
    val lastStopName: String,
)

/** Décalages (secondes depuis le départ du premier arrêt) d'une séquence d'arrêts, encodés par `TimeProfileCodec`. */
class GtfsTimeProfile(val patternId: Int, val offsets: ByteArray)

class GtfsTripRow(val serviceNum: Int, val patternId: Int, val profileId: Int, val startSeconds: Int)

class GtfsTimetable(
    val services: List<GtfsService>,
    val serviceDates: List<GtfsServiceDate>,
    val patterns: List<GtfsPattern>,
    val profiles: List<GtfsTimeProfile>,
    val trips: List<GtfsTripRow>,
    /** Courses de `stop_times.txt` écartées à l'import (sans heure exploitable, sans service, doublons...) : comptées, jamais bloquantes. */
    val skippedTrips: Int = 0,
) {
    val isEmpty: Boolean get() = trips.isEmpty()

    companion object {
        val EMPTY = GtfsTimetable(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    }
}

/** Date `yyyyMMdd` en entier (ordre chronologique = ordre numérique). */
fun LocalDate.toGtfsDate(): Int = year * 10_000 + monthValue * 100 + dayOfMonth

private fun DayOfWeek.bit(): Int = 1 shl (value - 1)

/** Bits des jours de la semaine (`weekdays`) depuis les sept colonnes de `calendar.txt` (lundi d'abord). */
fun weekdayBits(flags: List<Boolean>): Int = flags.withIndex().fold(0) { acc, (i, on) -> if (on) acc or (1 shl i) else acc }

/**
 * Numéros des services circulant à [date] : exception « retiré » prioritaire, puis « ajouté », sinon calendrier hebdomadaire
 * borné par ses dates de début et de fin.
 */
fun activeServiceNums(services: List<GtfsService>, exceptionsOfDate: List<GtfsServiceDate>, date: LocalDate): Set<Int> {
    val day = date.toGtfsDate()
    val bit = date.dayOfWeek.bit()
    val removed = exceptionsOfDate.filter { !it.added }.map { it.serviceNum }.toSet()
    val added = exceptionsOfDate.filter { it.added }.map { it.serviceNum }.toSet()
    val result = HashSet<Int>()
    services.forEachIndexed { num, s ->
        val regular = s.weekdays and bit != 0 && s.startDate != 0 && day >= s.startDate && day <= s.endDate
        if (num !in removed && (num in added || regular)) result += num
    }
    return result
}

/** Un passage théorique à l'arrêt consulté, pour une date donnée. */
data class ScheduledPassage(
    val tripId: Long,
    /** Indice de l'arrêt dans la séquence de la course (un arrêt peut apparaître deux fois dans une boucle). */
    val stopIndex: Int,
    /** Secondes depuis minuit du jour affiché, de 0 à 86 399 (le service de la veille passé minuit est ramené dans ce jour). */
    val secondsOfDay: Int,
    val terminus: String,
) {
    val hour: Int get() = secondsOfDay / 3600
    val minute: Int get() = secondsOfDay / 60 % 60
}

/** Un arrêt d'une course, avec son heure théorique. */
data class CourseStop(
    val stopRef: String,
    val name: String,
    /** Secondes depuis le début du jour de service (peut dépasser 86 400 pour un service de nuit). */
    val seconds: Int,
    val latitude: Double?,
    val longitude: Double?,
)

data class CourseDetail(
    val tripId: Long,
    val lineRef: String,
    val directionRef: String,
    val stops: List<CourseStop>,
    /** Indice de l'arrêt de montée dans [stops] (celui d'où l'on est parti de la fiche), `null` si inconnu. */
    val boardingIndex: Int?,
) {
    val terminus: String get() = stops.lastOrNull()?.name.orEmpty()
    val boarding: CourseStop? get() = boardingIndex?.let(stops::getOrNull)
}

/** Horaires théoriques du GTFS (lecture seule). Toutes les méthodes tolèrent l'absence de données. */
interface ScheduleSource {
    /** Vrai si des horaires sont stockés (faux avant le premier import complet, ex. base de la version précédente). */
    suspend fun isAvailable(): Boolean

    /**
     * Vrai si les horaires stockés ne sont que l'extrait embarqué (quelques dizaines de courses) : une absence de passage n'y prouve
     * rien, les horaires complets sont en attente de téléchargement.
     */
    suspend fun isPartial(): Boolean = false

    /** Passages théoriques du couple [lineRef] + [directionRef] à [stopRef] le [date], triés par heure. */
    suspend fun passagesOn(stopRef: String, lineRef: String, directionRef: String, date: LocalDate): List<ScheduledPassage>

    /** Arrêts et heures de la course [tripId] ; `null` si elle n'existe plus (GTFS remplacé entre-temps). */
    suspend fun course(tripId: Long, boardingStopIndex: Int?): CourseDetail?

    /**
     * Séquences d'arrêts (quais, dans l'ordre de la course) du couple [lineRef] + [directionRef] : une par variante de parcours.
     * Sert à proposer, sur la carte, les arrêts situés après la montée (C4). Vide si le GTFS n'a pas d'horaires.
     */
    suspend fun stopSequences(lineRef: String, directionRef: String): List<List<String>> = emptyList()
}

/** Sans horaires : tout est vide (repli et tests). */
object NoSchedule : ScheduleSource {
    override suspend fun isAvailable() = false
    override suspend fun passagesOn(stopRef: String, lineRef: String, directionRef: String, date: LocalDate) = emptyList<ScheduledPassage>()
    override suspend fun course(tripId: Long, boardingStopIndex: Int?): CourseDetail? = null
}

/** « HH:mm » d'une heure de service en secondes (peut dépasser 24 h : 25:10 s'affiche « 01:10 »). */
fun Int.serviceClock(): String = "%02d:%02d".format(this / 3600 % 24, this / 60 % 60)
