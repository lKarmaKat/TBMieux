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
)

data class Itinerary(val steps: List<Step>) {
    /** Marge réellement appliquée avant l'étape [index] : toujours 0 pour la première. */
    fun marginBefore(index: Int): Int = if (index == 0) 0 else steps[index].walkMarginMinutes
}

/**
 * Plage d'activation : jours de la semaine et heures de début (incluse) et de fin (exclue), fuseau Europe/Paris.
 * Une plage qui passe minuit n'est pas gérée : [isValid] exige `start < end` (à découper en deux trajets).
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

        /** « Toute la journée » : 00:00 à 23:59 (la fin est exclue, la dernière minute n'est donc pas couverte). */
        fun allDay(days: Set<DayOfWeek> = emptySet()) = ActivationRange(days.ifEmpty { ALL_DAYS }, LocalTime.MIN, LocalTime.of(23, 59))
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
            if (step.boardStopRef == step.alightStopRef) add(TripError.SameStop(i, s))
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
 * Début inclus, fin exclue. L'ordre des trajets n'en dépend jamais.
 */
fun isActive(trip: Trip, now: Instant): Boolean {
    val range = trip.range ?: return true
    val local = now.atZone(ParisZone)
    return local.dayOfWeek in range.days &&
        !local.toLocalTime().isBefore(range.start) &&
        local.toLocalTime().isBefore(range.end)
}

fun isActive(trip: Trip, clock: Clock): Boolean = isActive(trip, clock.instant())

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
