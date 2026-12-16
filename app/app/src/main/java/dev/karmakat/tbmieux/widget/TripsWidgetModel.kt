package dev.karmakat.tbmieux.widget

import android.content.res.Resources
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.ChainOutcome
import dev.karmakat.tbmieux.domain.ItineraryResult
import dev.karmakat.tbmieux.domain.ItineraryStatus
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.domain.TripResult
import dev.karmakat.tbmieux.domain.TripResultsSnapshot
import dev.karmakat.tbmieux.domain.isActive
import dev.karmakat.tbmieux.domain.status
import dev.karmakat.tbmieux.domain.upcoming
import dev.karmakat.tbmieux.ui.trips.TripResultTexts
import java.time.Instant

/** Une ligne d'itinéraire d'un trajet actif : pastilles, départ + « dans N min », durée, arrivée ; ou un message grisé. */
data class TripWidgetItineraryLine(
    val number: Int,
    val lineCodes: List<String>,
    val departureText: String?,
    val inText: String?,
    val durationText: String?,
    /** « → 18:57 » ; `null` sans arrêt de descente. */
    val arrivalText: String?,
    /** Arrivée la plus tôt du trajet : en vert. */
    val fastest: Boolean,
    /** Au moins une heure sans temps réel : icône « pas de suivi » devant le départ. */
    val theoretical: Boolean,
    /** « Aucun départ », « Données indisponibles »... à la place des heures. */
    val message: String?,
    val description: String,
)

/**
 * Un trajet dans la liste. Actif avec au moins un départ : [itineraries] détaillés. Inactif, ou actif sans aucun départ :
 * ligne compacte atténuée ([dimmed]), sans heures ; [message] n'est posé que pour un trajet actif sans départ.
 */
data class TripWidgetRow(
    val tripId: Long,
    val name: String,
    val active: Boolean,
    val dimmed: Boolean,
    /** Codes de ligne distincts de tous les itinéraires (pastilles de la ligne compacte). */
    val lineCodes: List<String>,
    val itineraries: List<TripWidgetItineraryLine>,
    val message: String?,
    val description: String,
)

data class TripsWidgetUiModel(
    val rows: List<TripWidgetRow>,
    /** Texte quand il n'y a aucun trajet. */
    val emptyText: String?,
    val emptyDescription: String?,
    val updatedText: String?,
    val headerDescription: String,
    val refreshDescription: String,
    val refreshing: Boolean,
)

/**
 * Modèle d'affichage du widget des trajets (specs/08 §2) : pur, sans accès aux données. Ordre des trajets inchangé ; seul le
 * trajet « actif » (plage, horloge Europe/Paris) est détaillé ; aucun actif : tous atténués ; un trajet actif sans départ est
 * grisé à sa place. Le plus rapide (arrivée la plus tôt) est marqué ; les départs passés sont écartés.
 */
class TripsWidgetModelFactory(private val resources: Resources) {
    private val texts = TripResultTexts(resources)

    fun create(trips: List<Trip>, snapshot: TripResultsSnapshot, now: Instant, refreshing: Boolean): TripsWidgetUiModel {
        val rows = trips.map { row(it, snapshot, now) }
        val computedAt = trips.mapNotNull { snapshot.results[it.id]?.computedAt }.minOrNull()
        val updated = computedAt?.let { texts.clock(it) }
        return TripsWidgetUiModel(
            rows = rows,
            emptyText = if (trips.isEmpty()) resources.getString(R.string.widget_trips_empty) else null,
            emptyDescription = if (trips.isEmpty()) resources.getString(R.string.widget_trips_empty_spoken) else null,
            updatedText = updated?.let { resources.getString(R.string.widget_updated, it) },
            headerDescription = if (updated != null) {
                resources.getString(R.string.widget_trips_header_description, texts.spokenClock(computedAt))
            } else {
                resources.getString(R.string.widget_trips_header_description_none)
            },
            refreshDescription = resources.getString(if (refreshing) R.string.widget_refreshing else R.string.widget_refresh),
            refreshing = refreshing,
        )
    }

    private fun row(trip: Trip, snapshot: TripResultsSnapshot, now: Instant): TripWidgetRow {
        val codes = trip.itineraries.flatMap { itinerary -> itinerary.steps.map { it.lineCode } }.distinct()
        val separator = resources.getString(R.string.trip_list_separator)
        if (!isActive(trip, now)) {
            val description = if (codes.isEmpty()) {
                resources.getString(R.string.widget_trips_inactive_no_lines_description, trip.name)
            } else {
                resources.getString(R.string.widget_trips_inactive_description, trip.name, codes.joinToString(separator))
            }
            return TripWidgetRow(trip.id, trip.name, active = false, dimmed = true, lineCodes = codes, itineraries = emptyList(), message = null, description = description)
        }
        val result = snapshot.results[trip.id]?.upcoming(now)
        val statuses = trip.itineraries.indices.map { result?.itineraries?.getOrNull(it)?.status }
        if (statuses.none { it == ItineraryStatus.Departures }) {
            val message = when {
                result == null -> resources.getString(if (trip.id in snapshot.failedTripIds) R.string.trip_unavailable_itinerary else R.string.trip_not_loaded)
                statuses.any { it is ItineraryStatus.Unavailable } -> resources.getString(R.string.trip_unavailable_itinerary)
                statuses.any { it == ItineraryStatus.Invalid } -> resources.getString(R.string.widget_trips_invalid)
                statuses.any { it == ItineraryStatus.StopNotServed } -> resources.getString(R.string.trip_stop_not_served)
                statuses.any { it == ItineraryStatus.IncompleteTimetable } -> resources.getString(R.string.trip_timetable_incomplete)
                else -> resources.getString(R.string.trip_none_departure)
            }
            return TripWidgetRow(
                trip.id, trip.name, active = true, dimmed = true, lineCodes = codes, itineraries = emptyList(), message = message,
                description = resources.getString(R.string.widget_trips_dimmed_description, trip.name, message),
            )
        }
        val lines = trip.itineraries.indices.map { index -> line(trip, index, result, now) }
        return TripWidgetRow(
            trip.id, trip.name, active = true, dimmed = false, lineCodes = codes, itineraries = lines, message = null,
            description = resources.getString(R.string.widget_trips_active_description, trip.name),
        )
    }

    private fun line(trip: Trip, index: Int, result: TripResult?, now: Instant): TripWidgetItineraryLine {
        val number = index + 1
        val codes = trip.itineraries[index].steps.map { it.lineCode }.distinct()
        val itinerary: ItineraryResult? = result?.itineraries?.getOrNull(index)
        val chain: ChainOutcome.Complete? = itinerary?.firstComplete
        if (chain == null) {
            val message = when (itinerary?.status) {
                is ItineraryStatus.Unavailable -> resources.getString(R.string.trip_unavailable_itinerary)
                ItineraryStatus.Invalid -> resources.getString(R.string.widget_trips_invalid)
                ItineraryStatus.StopNotServed -> resources.getString(R.string.trip_stop_not_served)
                ItineraryStatus.IncompleteTimetable -> resources.getString(R.string.trip_timetable_incomplete)
                else -> resources.getString(R.string.trip_none_departure)
            }
            val description = when (itinerary?.status) {
                is ItineraryStatus.Unavailable -> resources.getString(R.string.trip_spoken_row_unavailable, trip.name, number)
                ItineraryStatus.Invalid -> resources.getString(R.string.widget_trips_row_invalid, trip.name, number)
                ItineraryStatus.StopNotServed -> resources.getString(R.string.trip_spoken_row_stop_not_served, trip.name, number)
                ItineraryStatus.IncompleteTimetable -> resources.getString(R.string.trip_spoken_row_incomplete, trip.name, number)
                else -> resources.getString(R.string.trip_spoken_row_none, trip.name, number)
            }
            return TripWidgetItineraryLine(number, codes, null, null, null, null, fastest = false, theoretical = false, message = message, description = description)
        }
        val fastest = result.fastestIndex == index
        return TripWidgetItineraryLine(
            number = number,
            lineCodes = codes,
            departureText = texts.clock(chain.departureAt),
            inText = texts.inMinutes(chain.departureAt, now),
            durationText = texts.minutes(texts.wholeMinutes(chain.departureAt, chain.arrivalAt)).takeIf { chain.hasArrival },
            arrivalText = resources.getString(R.string.widget_trips_arrival, texts.clock(chain.arrivalAt)).takeIf { chain.hasArrival },
            fastest = fastest,
            theoretical = chain.hasTheoreticalTimes,
            message = null,
            description = texts.spokenItinerary(trip.name, number, chain, fastest, now),
        )
    }
}
