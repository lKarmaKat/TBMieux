package dev.karmakat.tbmieux.ui.trips

import android.content.res.Resources
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.ItineraryResult
import dev.karmakat.tbmieux.domain.ItineraryStatus
import dev.karmakat.tbmieux.domain.status
import java.time.Instant

/** Ligne d'horaire d'un itinéraire dans « Mes trajets » : [isDeparture] = un vrai départ (sinon, la raison de son absence, grisée). */
data class DepartureLine(val text: String, val isDeparture: Boolean)

/**
 * « Départ 10:25 (dans 52 min) · Arrivée 11:10 » pour le premier départ à venir de [result] ; sinon « Aucun départ », « Données
 * indisponibles »... `null` tant que rien n'a été calculé. [result] doit déjà être réduit aux départs à venir.
 */
fun departureLine(resources: Resources, result: ItineraryResult?, now: Instant): DepartureLine? {
    result ?: return null
    val texts = TripResultTexts(resources)
    val chain = result.firstComplete
    if (chain != null) {
        val departure = resources.getString(R.string.trip_footer_departure, texts.clock(chain.departureAt), texts.inMinutes(chain.departureAt, now))
        val arrival = if (chain.hasArrival) " · " + resources.getString(R.string.trip_footer_arrival, texts.clock(chain.arrivalAt)) else ""
        val theoretical = if (chain.hasTheoreticalTimes) " · " + resources.getString(R.string.trip_card_theoretical) else ""
        return DepartureLine(departure + arrival + theoretical, isDeparture = true)
    }
    val text = when (result.status) {
        is ItineraryStatus.Unavailable -> R.string.trip_unavailable_itinerary
        ItineraryStatus.Invalid -> R.string.trip_card_invalid
        ItineraryStatus.StopNotServed -> R.string.trip_stop_not_served
        ItineraryStatus.IncompleteTimetable -> R.string.trip_timetable_incomplete
        else -> R.string.trip_none_departure
    }
    return DepartureLine(resources.getString(text), isDeparture = false)
}
