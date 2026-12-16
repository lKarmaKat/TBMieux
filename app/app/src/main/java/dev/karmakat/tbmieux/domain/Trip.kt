package dev.karmakat.tbmieux.domain

import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime

/** Marges de marche proposées avant une étape (minutes), specs/08 §1. */
val WALK_MARGIN_CHOICES: List<Int> = listOf(0, 1, 2, 3, 5, 10)

const val DEFAULT_WALK_MARGIN_MINUTES = 2
const val MAX_ITINERARIES = 3

/**
 * Fin de plage « 24:00 » (minuit, fin de la journée) : `LocalTime` ne sait pas représenter 24:00, on utilise [LocalTime.MAX].
 * Stockée comme 1440 minutes ; une plage qui s'y termine couvre donc toute la dernière minute (23:59:59 comprise).
 */
val END_OF_DAY: LocalTime = LocalTime.MAX

/**
 * Étape : une ligne, un arrêt de montée, un sens, un arrêt de descente. Les libellés (code de ligne, noms d'arrêts, sens) sont
 * mis en cache à la création, comme pour les favoris.
 *
 * @property walkMarginMinutes marge de marche avant l'étape ; **ignorée pour la 1re étape** d'un itinéraire (voir [Itinerary.marginBefore]).
 */
data class Step(
    val lineRef: String,
    val lineCode: String,
    val boardStopRef: String,
    val boardStopName: String,
    val directionRef: String,
    val directionLabel: String,
    val alightStopRef: String,
    val alightStopName: String,
    val walkMarginMinutes: Int = DEFAULT_WALK_MARGIN_MINUTES,
) {
    /**
     * Faux pour un favori converti en trajet (S9b) : aucun arrêt de descente (`alightStopRef` vide), le détail n'affiche alors que
     * le départ. Seule la dernière étape d'un itinéraire peut être dans ce cas.
     */
    val hasAlight: Boolean get() = alightStopRef.isNotEmpty()
}

data class Itinerary(val steps: List<Step>) {
    /** Marge réellement appliquée avant l'étape [index] : toujours 0 pour la première. */
    fun marginBefore(index: Int): Int = if (index == 0) 0 else steps[index].walkMarginMinutes
}

/**
 * Plage d'activation : jours de la semaine et heures de début (incluse) et de fin (exclue), fuseau Europe/Paris ; une fin à
 * [END_OF_DAY] (24:00) couvre le reste de la journée. Une plage qui passe minuit n'est pas gérée : [isValid] exige `start < end` (à découper en deux trajets).
 */
data class ActivationRange(val days: Set<DayOfWeek>, val start: LocalTime, val end: LocalTime) {
    val error: RangeError?
        get() = when {
            days.isEmpty() -> RangeError.NoDay
            !start.isBefore(end) -> RangeError.StartNotBeforeEnd
            else -> null
        }

    val isValid: Boolean get() = error == null

    companion object {
        private val ALL_DAYS = DayOfWeek.entries.toSet()
        private val WEEK_DAYS = setOf(
            DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
        )

        /** Raccourcis « Matin » et « Soir » : ne préremplissent que les heures (les jours en place sont conservés, sinon lundi-vendredi). */
        fun morning(days: Set<DayOfWeek> = emptySet()) = ActivationRange(days.ifEmpty { WEEK_DAYS }, LocalTime.of(6, 30), LocalTime.of(12, 0))

        fun evening(days: Set<DayOfWeek> = emptySet()) = ActivationRange(days.ifEmpty { WEEK_DAYS }, LocalTime.of(16, 30), LocalTime.of(20, 0))

        /** « Toute la journée » : 00:00 à 24:00 ([END_OF_DAY]), sans trou à 23:59. */
        fun allDay(days: Set<DayOfWeek> = emptySet()) = ActivationRange(days.ifEmpty { ALL_DAYS }, LocalTime.MIN, END_OF_DAY)
    }
}

enum class RangeError { NoDay, StartNotBeforeEnd }

/**
 * Trajet : un but, 1 à 3 itinéraires, une plage d'activation. [range] `null` = toujours actif (cas des favoris convertis en S9b).
 * [id] = 0 pour un trajet pas encore enregistré.
 */
data class Trip(
    val id: Long,
    val name: String,
    /** Rang dans la liste : suite 0..n-1 sans trou. */
    val position: Int,
    val itineraries: List<Itinerary>,
    val range: ActivationRange?,
)

/** Raisons de refus à l'enregistrement. */
sealed interface TripError {
    data object NameBlank : TripError
    data object NoItinerary : TripError
    data object TooManyItineraries : TripError
    data class ItineraryEmpty(val itineraryIndex: Int) : TripError
    data class SameStop(val itineraryIndex: Int, val stepIndex: Int) : TripError
    data class BadMargin(val itineraryIndex: Int, val stepIndex: Int) : TripError
    data class BadRange(val error: RangeError) : TripError
}

fun validateTrip(trip: Trip): List<TripError> = buildList {
    if (trip.name.isBlank()) add(TripError.NameBlank)
    if (trip.itineraries.isEmpty()) add(TripError.NoItinerary)
    if (trip.itineraries.size > MAX_ITINERARIES) add(TripError.TooManyItineraries)
    trip.itineraries.forEachIndexed { i, itinerary ->
        if (itinerary.steps.isEmpty()) add(TripError.ItineraryEmpty(i))
        itinerary.steps.forEachIndexed { s, step ->
            if (step.hasAlight && step.boardStopRef == step.alightStopRef) add(TripError.SameStop(i, s))
            if (step.walkMarginMinutes !in WALK_MARGIN_CHOICES) add(TripError.BadMargin(i, s))
        }
    }
    trip.range?.error?.let { add(TripError.BadRange(it)) }
}

/** Trajet prêt à stocker : nom sans espaces autour, marge de la 1re étape remise à 0 (elle est ignorée). */
fun Trip.normalized(): Trip = copy(
    name = name.trim(),
    itineraries = itineraries.map { itinerary ->
        Itinerary(itinerary.steps.mapIndexed { index, step -> if (index == 0) step.copy(walkMarginMinutes = 0) else step })
    },
)

/**
 * Un trajet est actif si le jour et l'heure de [now] (fuseau Europe/Paris) tombent dans sa plage ; sans plage, il l'est toujours.
 * Début inclus, fin exclue (sauf une fin à 24:00, qui couvre la journée jusqu'à son terme). L'ordre des trajets n'en dépend jamais.
 */
fun isActive(trip: Trip, now: Instant): Boolean {
    val range = trip.range ?: return true
    val local = now.atZone(ParisZone)
    val time = local.toLocalTime()
    return local.dayOfWeek in range.days &&
        !time.isBefore(range.start) &&
        (range.end == END_OF_DAY || time.isBefore(range.end))
}

fun isActive(trip: Trip, clock: Clock): Boolean = isActive(trip, clock.instant())

/**
 * Prochaine borne de plage (début ou fin d'un trajet, fuseau Europe/Paris, jours de la semaine de la plage) strictement après
 * [now] ; `null` si aucun trajet n'a de plage utilisable. Une fin à 24:00 ([END_OF_DAY]) tombe à minuit. Cherche sur 8 jours
 * (une semaine de plage + le jour courant).
 */
fun nextRangeBoundary(trips: List<Trip>, now: Instant): Instant? {
    val today = now.atZone(ParisZone).toLocalDate()
    var best: Instant? = null
    for (trip in trips) {
        val range = trip.range?.takeIf { it.isValid } ?: continue
        for (offset in 0L..8L) {
            val date = today.plusDays(offset)
            if (date.dayOfWeek !in range.days) continue
            val start = date.atTime(range.start).atZone(ParisZone).toInstant()
            val end = (if (range.end == END_OF_DAY) date.plusDays(1).atStartOfDay() else date.atTime(range.end)).atZone(ParisZone).toInstant()
            for (candidate in listOf(start, end)) {
                if (candidate.isAfter(now) && (best == null || candidate.isBefore(best))) best = candidate
            }
        }
    }
    return best
}

interface TripRepository {
    /** Trajets dans l'ordre fixe choisi par l'utilisateur. */
    val trips: kotlinx.coroutines.flow.Flow<List<Trip>>

    suspend fun get(id: Long): Trip?

    /**
     * Crée (id = 0, ajouté en fin de liste) ou remplace (id existant) un trajet, en une transaction. Refuse un trajet invalide
     * ([IllegalArgumentException]). Renvoie l'identifiant, ou `null` si le trajet modifié n'existe plus.
     */
    suspend fun save(trip: Trip): Long?

    /** Supprime et referme le trou de positions ; renvoie le trajet supprimé, `null` s'il n'existait pas. */
    suspend fun delete(id: Long): Trip?

    /** Applique l'ordre donné (identifiants) ; les trajets absents de la liste suivent dans leur ordre actuel. */
    suspend fun reorder(orderedIds: List<Long>)
}
