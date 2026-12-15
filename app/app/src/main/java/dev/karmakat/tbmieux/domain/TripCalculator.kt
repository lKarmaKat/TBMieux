package dev.karmakat.tbmieux.domain

import java.time.Duration
import java.time.Instant

/** Une étape calculée d'une chaîne : la course choisie, les heures de montée et de descente, l'attente avant l'étape. */
data class StepLeg(
    val stepIndex: Int,
    val step: Step,
    /** Course d'estimated-timetable (avec le suffixe `:LOC`). */
    val vehicleJourneyRef: String,
    val boardAt: Instant,
    /** Faux : [boardAt] est l'heure théorique (pas de temps réel exploitable). */
    val boardRealtime: Boolean,
    val alightAt: Instant,
    val alightRealtime: Boolean,
    /** Marge de marche appliquée avant cette étape (0 pour la 1re). */
    val marginMinutes: Int,
    /** Attente avant l'étape = arrivée précédente → montée, marge comprise ; `null` pour la 1re étape. */
    val waitBefore: Duration?,
) {
    val rideDuration: Duration get() = Duration.between(boardAt, alightAt).coerceAtLeast(Duration.ZERO)
    /** Faux si l'étape n'a pas d'arrêt de descente : [alightAt] vaut alors [boardAt] et ne doit pas être affiché. */
    val hasArrival: Boolean get() = step.hasAlight
    val isTheoretical: Boolean get() = !boardRealtime || (hasArrival && !alightRealtime)
}

enum class ChainFailure {
    /** Horaire de la ligne et du sens indisponible (échec réseau ou réponse invalide). */
    TimetableUnavailable,

    /** Le passage de stop-monitoring n'a pas de course correspondante dans estimated-timetable. */
    JourneyUnknown,

    /** La course de l'étape 1 est annulée. */
    Cancelled,

    /** L'arrêt de montée n'est pas desservi par la course (ou par aucune course). */
    BoardStopNotServed,

    /** L'arrêt de descente est absent de la course (ou de toutes les courses qui passent à la montée). */
    AlightStopNotServed,

    /** Itinéraire invalide : l'arrêt de descente est situé AVANT la montée dans la course. */
    AlightBeforeBoard,

    /** Aucune course ne part de l'arrêt de correspondance à l'heure d'arrivée précédente + marge, ou après (fin de service). */
    NoDeparture,
}

/** Résultat de la chaîne qui commence par un passage donné à l'arrêt de montée de la 1re étape. */
sealed interface ChainOutcome {
    /** Heure de montée à la 1re étape (sert à ordonner les départs). */
    val departureAt: Instant

    data class Complete(val legs: List<StepLeg>) : ChainOutcome {
        override val departureAt: Instant get() = legs.first().boardAt
        val departureRealtime: Boolean get() = legs.first().boardRealtime
        val arrivalAt: Instant get() = legs.last().alightAt

        /** Faux si la dernière étape n'a pas d'arrêt de descente (favori converti) : ni arrivée ni durée à afficher. */
        val hasArrival: Boolean get() = legs.last().hasArrival
        val arrivalRealtime: Boolean get() = legs.last().alightRealtime

        /** Durée totale jusqu'à l'arrêt d'arrivée, attentes comprises. */
        val totalDuration: Duration get() = Duration.between(departureAt, arrivalAt).coerceAtLeast(Duration.ZERO)

        /** Au moins une heure vient de l'horaire théorique : à signaler. */
        val hasTheoreticalTimes: Boolean get() = legs.any { it.isTheoretical }
    }

    data class Failed(
        val boarding: Departure,
        override val departureAt: Instant,
        val stepIndex: Int,
        val reason: ChainFailure,
    ) : ChainOutcome {
        /** Itinéraire incohérent (descente avant montée) : à signaler, pas un simple « aucun départ ». */
        val isInvalidItinerary: Boolean get() = reason == ChainFailure.AlightBeforeBoard
    }
}

/** Chaînes calculées d'un itinéraire, triées par heure de départ. */
data class ItineraryResult(
    val itinerary: Itinerary,
    val chains: List<ChainOutcome>,
    /** Échec de récupération des passages à l'arrêt de montée (aucune chaîne calculée) ; `null` sinon. */
    val dataFailure: RefreshFailure? = null,
) {
    val completeChains: List<ChainOutcome.Complete> get() = chains.filterIsInstance<ChainOutcome.Complete>()

    /** Premier départ utilisable : celui qui sert à comparer les itinéraires. */
    val firstComplete: ChainOutcome.Complete? get() = completeChains.firstOrNull()

    /** Aucun départ utilisable : « Aucun départ » (explicite, jamais une exception). */
    val hasNoDeparture: Boolean get() = firstComplete == null

    /** Itinéraire déclaré invalide (descente avant montée) par au moins une chaîne. */
    val isInvalid: Boolean get() = chains.any { it is ChainOutcome.Failed && it.isInvalidItinerary }

    /** Départ précédent (course précédente à la 1re étape, chaîne recalculée) ; `null` au premier. */
    fun previousOf(current: ChainOutcome.Complete): ChainOutcome.Complete? {
        val list = completeChains
        val i = list.indexOf(current)
        return if (i > 0) list[i - 1] else null
    }

    /** Départ suivant ; `null` au dernier disponible (fin de service : bouton grisé). */
    fun nextOf(current: ChainOutcome.Complete): ChainOutcome.Complete? {
        val list = completeChains
        val i = list.indexOf(current)
        return if (i in 0 until list.lastIndex) list[i + 1] else null
    }
}

/** Index de l'itinéraire à l'arrivée la plus tôt (égalité : le premier de la liste) ; `null` si aucun n'a de départ. */
fun fastestItineraryIndex(results: List<ItineraryResult>): Int? =
    results.withIndex()
        .mapNotNull { (i, r) -> r.firstComplete?.takeIf { it.hasArrival }?.let { i to it.arrivalAt } }
        .minWithOrNull(compareBy<Pair<Int, Instant>> { it.second }.thenBy { it.first })
        ?.first

/**
 * Moteur de calcul pur (sans Android ni réseau) des itinéraires. Pour chaque prochain passage à l'arrêt de montée de la
 * 1re étape, la chaîne est : course du passage (liée par `DatedVehicleJourneyRef + ":LOC"`) → arrivée à l'arrêt de
 * descente → étape suivante = première course qui part de l'arrêt de correspondance à (arrivée + marge) ou après, etc.
 * Aucune marge de sécurité supplémentaire au-delà de celle choisie par l'utilisateur.
 */
object TripCalculator {

    /**
     * @param departures prochains passages à l'arrêt de montée de la 1re étape (stop-monitoring) ; ceux d'une autre ligne
     * ou d'un autre sens sont ignorés.
     * @param timetables horaire d'un couple ligne + sens, `null` s'il est indisponible.
     */
    fun compute(
        itinerary: Itinerary,
        departures: List<Departure>,
        timetables: (lineRef: String, directionRef: String) -> EstimatedTimetable?,
    ): ItineraryResult {
        val first = itinerary.steps.firstOrNull() ?: return ItineraryResult(itinerary, emptyList())
        val chains = departures
            .filter { it.lineRef == first.lineRef && it.directionRef == first.directionRef }
            .mapNotNull { dep -> departureTime(dep)?.let { dep to it } }
            .map { (dep, at) -> computeChain(itinerary, dep, at, timetables) }
            .sortedBy { it.departureAt } // tri stable : à égalité, l'ordre de stop-monitoring
        return ItineraryResult(itinerary, chains)
    }

    private fun departureTime(dep: Departure): Pair<Instant, Boolean>? =
        (dep.expectedAt?.let { it to true }) ?: dep.aimedAt?.let { it to false }

    private fun computeChain(
        itinerary: Itinerary,
        dep: Departure,
        depAt: Pair<Instant, Boolean>,
        timetables: (String, String) -> EstimatedTimetable?,
    ): ChainOutcome {
        fun fail(stepIndex: Int, reason: ChainFailure) = ChainOutcome.Failed(dep, depAt.first, stepIndex, reason)

        val step0 = itinerary.steps[0]
        if (!step0.hasAlight && itinerary.steps.size == 1) {
            // Favori converti : seul le départ de stop-monitoring compte, aucun horaire n'est nécessaire.
            val leg = StepLeg(
                stepIndex = 0, step = step0, vehicleJourneyRef = dep.journeyRef?.let { "$it:LOC" } ?: "",
                boardAt = depAt.first, boardRealtime = depAt.second, alightAt = depAt.first, alightRealtime = depAt.second,
                marginMinutes = 0, waitBefore = null,
            )
            return ChainOutcome.Complete(listOf(leg))
        }
        val tt0 = timetables(step0.lineRef, step0.directionRef) ?: return fail(0, ChainFailure.TimetableUnavailable)
        val journey = dep.journeyRef?.let(tt0::findForDeparture) ?: return fail(0, ChainFailure.JourneyUnknown)
        if (journey.cancelled) return fail(0, ChainFailure.Cancelled)
        val located = locate(journey, step0, ready = null, hint = depAt.first)
        if (located is Located.Missing) return fail(0, located.reason)
        located as Located.Found
        val legs = mutableListOf(
            StepLeg(
                stepIndex = 0, step = step0, vehicleJourneyRef = journey.vehicleJourneyRef,
                // L'heure de montée affichée est celle de stop-monitoring (la plus fraîche) ; l'arrivée vient de l'horaire.
                boardAt = depAt.first, boardRealtime = depAt.second,
                alightAt = located.alight.alightTime.at, alightRealtime = located.alight.alightTime.isRealtime,
                marginMinutes = 0, waitBefore = null,
            ),
        )
        for (index in 1 until itinerary.steps.size) {
            val step = itinerary.steps[index]
            val tt = timetables(step.lineRef, step.directionRef) ?: return fail(index, ChainFailure.TimetableUnavailable)
            val margin = itinerary.marginBefore(index)
            val previousArrival = legs.last().alightAt
            val ready = previousArrival.plus(Duration.ofMinutes(margin.toLong()))
            when (val next = nextLeg(tt, step, index, ready, previousArrival, margin)) {
                is NextLeg.Failed -> return fail(index, next.reason)
                is NextLeg.Ok -> legs += next.leg
            }
        }
        return ChainOutcome.Complete(legs)
    }

    private sealed interface NextLeg {
        data class Ok(val leg: StepLeg) : NextLeg
        data class Failed(val reason: ChainFailure) : NextLeg
    }

    private fun nextLeg(tt: EstimatedTimetable, step: Step, index: Int, ready: Instant, previousArrival: Instant, margin: Int): NextLeg {
        val live = tt.journeys.filter { !it.cancelled }
        // Cohérence globale : si aucune course ne va de la montée à la descente, inutile de chercher une heure.
        val anyOk = live.any { locate(it, step, ready = null, hint = null) is Located.Found }
        if (!anyOk) {
            val reasons = live.mapNotNull { (locate(it, step, ready = null, hint = null) as? Located.Missing)?.reason }
            val reason = when {
                ChainFailure.AlightBeforeBoard in reasons -> ChainFailure.AlightBeforeBoard
                ChainFailure.AlightStopNotServed in reasons -> ChainFailure.AlightStopNotServed
                reasons.isNotEmpty() -> ChainFailure.BoardStopNotServed
                else -> ChainFailure.NoDeparture // aucune course (toutes annulées ou horaire vide)
            }
            return NextLeg.Failed(reason)
        }
        var best: Pair<EstimatedJourney, Located.Found>? = null
        for (journey in live) {
            val found = locate(journey, step, ready, hint = null) as? Located.Found ?: continue
            if (best == null || found.board.boardTime.at < best.second.board.boardTime.at) best = journey to found
        }
        val (journey, found) = best ?: return NextLeg.Failed(ChainFailure.NoDeparture)
        val boardAt = found.board.boardTime.at
        return NextLeg.Ok(
            StepLeg(
                stepIndex = index, step = step, vehicleJourneyRef = journey.vehicleJourneyRef,
                boardAt = boardAt, boardRealtime = found.board.boardTime.isRealtime,
                alightAt = found.alight.alightTime.at, alightRealtime = found.alight.alightTime.isRealtime,
                marginMinutes = margin, waitBefore = Duration.between(previousArrival, boardAt),
            ),
        )
    }

    private sealed interface Located {
        data class Found(val board: JourneyCall, val alight: JourneyCall) : Located
        data class Missing(val reason: ChainFailure) : Located
    }

    /**
     * Cherche dans la course l'arrêt de montée (départ à [ready] ou après ; sinon, l'occurrence la plus proche de [hint]) puis
     * l'arrêt de descente situé APRÈS. Un arrêt qui revient deux fois dans la course (boucle) est essayé à chaque occurrence.
     */
    private fun locate(journey: EstimatedJourney, step: Step, ready: Instant?, hint: Instant?): Located {
        val calls = journey.calls
        val boardIdx = calls.indices.filter { calls[it].stopPointRef == step.boardStopRef }
        if (boardIdx.isEmpty()) return Located.Missing(ChainFailure.BoardStopNotServed)
        val candidates = when {
            ready != null -> boardIdx.filter { calls[it].boardTime.at >= ready }
            hint != null -> boardIdx.sortedBy { Duration.between(hint, calls[it].boardTime.at).abs() }
            else -> boardIdx
        }
        for (b in candidates) {
            val a = if (step.hasAlight) (b + 1 until calls.size).firstOrNull { calls[it].stopPointRef == step.alightStopRef } else b
            if (a != null) return Located.Found(calls[b], calls[a])
        }
        val alightBefore = step.hasAlight && calls.indices.any { calls[it].stopPointRef == step.alightStopRef && it <= boardIdx.first() }
        // Sans candidat à l'heure demandée, la course n'est simplement pas utilisable : ce n'est pas une incohérence.
        if (candidates.isEmpty()) return Located.Missing(ChainFailure.NoDeparture)
        return Located.Missing(if (alightBefore) ChainFailure.AlightBeforeBoard else ChainFailure.AlightStopNotServed)
    }
}
