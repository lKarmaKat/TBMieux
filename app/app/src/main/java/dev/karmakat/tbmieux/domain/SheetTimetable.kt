package dev.karmakat.tbmieux.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs

/** Cran de la fiche d'arrêt (specs/09 §3.3) : bandeau, mi-hauteur (ouverture) ou plein écran. */
enum class SheetDetent {
    Collapsed,
    Half,
    Full;

    /** Cran au-dessus (tirer vers le haut) ; le plus haut reste en place. */
    fun up(): SheetDetent = when (this) {
        Collapsed -> Half
        Half -> Full
        Full -> Full
    }

    /** Bouton ▲/▼ du volet des arrêts proches : réduit -> mi-hauteur -> plein écran -> réduit. */
    fun cycle(): SheetDetent = when (this) {
        Collapsed -> Half
        Half -> Full
        Full -> Collapsed
    }

    /** Cran au-dessous (tirer vers le bas) ; le plus bas reste en place. */
    fun down(): SheetDetent = when (this) {
        Full -> Half
        Half -> Collapsed
        Collapsed -> Collapsed
    }
}

/**
 * « Tous les horaires » d'un jour pour le couple sélectionné (specs/09 §3.3) : passages THÉORIQUES du GTFS, groupés par heure.
 * [hour] est l'heure choisie (pastille) ; `null` tant qu'aucun passage n'est connu.
 */
data class DayTimetable(
    val date: LocalDate,
    val loading: Boolean = true,
    /** Faux : le GTFS stocké n'a pas encore d'horaires (base de la version précédente, ré-import en cours). */
    val available: Boolean = true,
    val failed: Boolean = false,
    val passages: List<ScheduledPassage> = emptyList(),
    val hour: Int? = null,
    /** Seul l'extrait embarqué est stocké : une absence de passage n'est pas un vrai « aucun passage » (téléchargement en attente). */
    val partial: Boolean = false,
    /** Import des horaires complets relancé par l'utilisateur (« Réessayer ») en cours. */
    val importing: Boolean = false,
) {
    /** Heures (0 à 23) qui ont au moins un passage, dans l'ordre. */
    val hours: List<Int> get() = passages.map { it.hour }.distinct()

    /** Passages de l'heure choisie. */
    val hourPassages: List<ScheduledPassage> get() = passages.filter { it.hour == hour }

    /** Vrai « aucun passage ce jour-là » : horaires complets connus, mais rien ce jour-là pour ce sens. */
    val empty: Boolean get() = !loading && available && !failed && !partial && passages.isEmpty()

    /** Extrait embarqué seulement et rien ce jour-là : on ne peut pas dire qu'il n'y a pas de passage. */
    val emptyPartial: Boolean get() = !loading && available && !failed && partial && passages.isEmpty()

    /** Une action « Réessayer » (relancer l'import) a un sens : horaires absents ou extrait seulement. */
    val canRetryImport: Boolean get() = !loading && !importing && (!available || partial)
}

/** Détail d'une course ouvert depuis la liste des horaires (specs/09 §3.4). */
data class CourseView(
    /** Passage touché (heure et indice de l'arrêt de montée). */
    val passage: ScheduledPassage,
    val loading: Boolean = true,
    val detail: CourseDetail? = null,
    /** La course n'existe plus (GTFS remplacé entre-temps) ou la lecture a échoué. */
    val unavailable: Boolean = false,
)

/** Plafonds de navigation dans les dates : pas de passé (inutile), un mois devant (le GTFS TBM couvre quelques semaines à quelques mois). */
object TimetableDates {
    const val MAX_DAYS_AHEAD = 30L

    fun canGoPrevious(date: LocalDate, today: LocalDate) = date > today

    fun canGoNext(date: LocalDate, today: LocalDate) = date < today.plusDays(MAX_DAYS_AHEAD)

    /** Les jours proposés par le sélecteur de date (aujourd'hui compris). */
    fun choices(today: LocalDate): List<LocalDate> = (0..MAX_DAYS_AHEAD).map { today.plusDays(it) }
}

/**
 * Heure à présélectionner : aujourd'hui, la première heure à venir qui a des passages (sinon la dernière, tard le soir) ; un autre
 * jour, la première heure.
 */
fun defaultHour(passages: List<ScheduledPassage>, date: LocalDate, now: Instant): Int? {
    val hours = passages.map { it.hour }.distinct()
    if (hours.isEmpty()) return null
    val paris = now.atZone(ParisZone)
    if (paris.toLocalDate() != date) return hours.first()
    return hours.firstOrNull { it >= paris.hour } ?: hours.last()
}

/** Heure de l'horaire théorique d'un passage. */
val ScheduledPassage.clock: LocalTime get() = LocalTime.of(hour, minute)

/** Passage théorique rapproché d'un passage temps réel de stop-monitoring. */
data class RealtimeMatch(val passage: ScheduledPassage, val departure: Departure)

/** Écart toléré entre l'horaire théorique de stop-monitoring (`aimedAt`) et celui du GTFS pour dire que c'est la même course. */
val REALTIME_MATCH_TOLERANCE: Duration = Duration.ofMinutes(3)

/**
 * Rapproche les passages temps réel d'un couple de ses passages théoriques du jour [date] : un passage temps réel (horaire théorique
 * `aimedAt`, sinon `expectedAt`) est associé au passage du GTFS le plus proche à moins de [REALTIME_MATCH_TOLERANCE], chaque passage
 * du GTFS servant au plus une fois. Les départs d'un autre jour ou sans heure ne sont jamais associés.
 */
fun matchRealtime(passages: List<ScheduledPassage>, departures: List<Departure>, date: LocalDate): List<RealtimeMatch> {
    val free = passages.toMutableList()
    val result = ArrayList<RealtimeMatch>()
    val candidates = departures.mapNotNull { d ->
        val at = (d.aimedAt ?: d.expectedAt)?.atZone(ParisZone) ?: return@mapNotNull null
        if (at.toLocalDate() != date) null else d to (at.toLocalTime().toSecondOfDay())
    }.sortedBy { it.second }
    for ((departure, seconds) in candidates) {
        val best = free.minByOrNull { abs(it.secondsOfDay - seconds) } ?: continue
        if (abs(best.secondsOfDay - seconds) > REALTIME_MATCH_TOLERANCE.seconds) continue
        free -= best
        result += RealtimeMatch(best, departure)
    }
    return result
}

/** Passages temps réel rapprochés des horaires de l'heure affichée, et âge de la donnée (pastille « Mis à jour : N s »). */
data class HourRealtime(
    /** Affichage temps réel (règles de S3) par course du GTFS ; seulement les courses de l'heure choisie. */
    val byTrip: Map<Long, DepartureDisplay>,
    /** Secondes depuis la dernière actualisation de stop-monitoring ; `null` quand la liste ne mêle aucun passage temps réel. */
    val updatedSecondsAgo: Long?,
)

/**
 * Temps réel de l'heure choisie : seulement pour aujourd'hui (stop-monitoring ne parle que des prochaines minutes), avec les règles
 * de S3 ([DeparturePresenter]) ; les passages échus ou sans heure temps réel restent théoriques.
 */
fun StopSheet.hourRealtime(now: Instant, presenter: DeparturePresenter): HourRealtime {
    val table = timetable ?: return HourRealtime(emptyMap(), null)
    val key = selected ?: return HourRealtime(emptyMap(), null)
    val loaded = passages as? SheetPassages.Loaded ?: return HourRealtime(emptyMap(), null)
    if (table.date != now.atZone(ParisZone).toLocalDate()) return HourRealtime(emptyMap(), null)
    val age = DataAge.of(loaded.batch.responseAt, loaded.fetchedAt, now)
    val ofCouple = loaded.batch.departures.filter { it.lineRef == key.lineRef && it.directionRef == key.directionRef && it.expectedAt != null }
    val shownHour = table.hourPassages.map { it.tripId }.toSet()
    val byTrip = HashMap<Long, DepartureDisplay>()
    for (match in matchRealtime(table.passages, ofCouple, table.date)) {
        if (match.passage.tripId !in shownHour) continue
        presenter.presentAll(listOf(match.departure), now, showClockTimes = age.showClockTimes, limit = 1).firstOrNull()
            ?.takeIf { it.realTime }
            ?.let { byTrip[match.passage.tripId] = it }
    }
    val ago = if (byTrip.isEmpty()) null else Duration.between(loaded.fetchedAt, now).seconds.coerceAtLeast(0)
    return HourRealtime(byTrip, ago)
}
