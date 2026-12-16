package dev.karmakat.tbmieux.domain

import java.time.Duration
import java.time.Instant

/**
 * Heure d'un appel (arrivée ou départ) : théorique ([aimed]) et prévue en temps réel ([expected]).
 *
 * Une heure prévue **aberrante** est ignorée : plus de [MAX_EARLY] avant ou plus de [MAX_LATE] après la théorique (constaté
 * dans la vraie réponse : arrivée prévue 19 min avant la théorique à l'arrêt de départ). On retombe alors sur la théorique,
 * et [isRealtime] est faux : l'appelant doit la signaler comme « heure théorique ».
 *
 * [fallbackExpected] : heure prévue d'un autre champ du MÊME appel (le départ, pour une arrivée aberrante), déjà jugée
 * exploitable par l'appelant ; elle est préférée à la théorique quand [expected] est aberrante ou absente.
 */
data class CallTime(val aimed: Instant?, val expected: Instant?, val fallbackExpected: Instant? = null) {
    init {
        require(aimed != null || expected != null) { "CallTime sans aucune heure" }
    }

    private fun plausible(e: Instant): Boolean = aimed == null || (e >= aimed.minus(MAX_EARLY) && e <= aimed.plus(MAX_LATE))

    private val usableExpected: Instant?
        get() = expected?.takeIf(::plausible) ?: fallbackExpected?.takeIf(::plausible)

    /** Heure retenue : prévue si exploitable, sinon théorique. */
    val at: Instant get() = usableExpected ?: aimed ?: expected!!

    /** Vrai si [at] vient du temps réel. */
    val isRealtime: Boolean get() = usableExpected != null

    companion object {
        val MAX_EARLY: Duration = Duration.ofMinutes(5)
        val MAX_LATE: Duration = Duration.ofMinutes(90)
    }
}

/** Un arrêt d'une course. Au moins une des deux heures est présente (le mapper écarte les appels sans heure). */
data class JourneyCall(
    val stopPointRef: String,
    val arrival: CallTime?,
    val departure: CallTime?,
) {
    /** Heure à laquelle on monte : le départ, à défaut l'arrivée. */
    val boardTime: CallTime get() = departure ?: arrival!!

    /** Heure à laquelle on descend : l'arrivée, à défaut le départ. */
    val alightTime: CallTime get() = arrival ?: departure!!
}

/** Course (`EstimatedVehicleJourney`) : appels dans l'ordre de la réponse (= ordre de passage). */
data class EstimatedJourney(
    /** Ex. `bordeaux:ServiceJourney:b_268435503_15:LOC` (= `DatedVehicleJourneyRef` de stop-monitoring + `:LOC`). */
    val vehicleJourneyRef: String,
    val lineRef: String,
    val directionRef: String,
    val cancelled: Boolean,
    val calls: List<JourneyCall>,
)

/** Réponse `estimated-timetable` pour une ligne et un sens. */
data class EstimatedTimetable(
    val lineRef: String,
    val directionRef: String,
    val responseAt: Instant,
    val journeys: List<EstimatedJourney>,
) {
    private val byRef: Map<String, EstimatedJourney> by lazy { journeys.associateBy { it.vehicleJourneyRef } }

    /** Course liée à un `DatedVehicleJourneyRef` de stop-monitoring (ajoute le suffixe `:LOC`). */
    fun findForDeparture(datedVehicleJourneyRef: String): EstimatedJourney? =
        byRef[datedVehicleJourneyRef + LOC_SUFFIX] ?: byRef[datedVehicleJourneyRef]

    companion object {
        const val LOC_SUFFIX = ":LOC"
    }
}
