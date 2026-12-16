package dev.karmakat.tbmieux.ui.trips

import android.content.res.Resources
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.ChainOutcome
import dev.karmakat.tbmieux.domain.ItineraryResult
import dev.karmakat.tbmieux.domain.ItineraryStatus
import dev.karmakat.tbmieux.domain.StepLeg
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.domain.TripResult
import dev.karmakat.tbmieux.domain.status
import java.time.Instant

/** Onglet d'un itinéraire (1, 2 ou 3). */
data class DetailTab(
    val number: Int,
    /** Heure d'arrivée « HH:mm » ; `null` sans arrivée (aucun départ, données indisponibles, étape sans descente). */
    val arrivalText: String?,
    val fastest: Boolean,
    val selected: Boolean,
    /** Grisé : aucun départ ou données indisponibles. */
    val dimmed: Boolean,
    val description: String,
)

/** Ligne d'étape : montée (arrêt + heure) puis, si l'étape a un arrêt de descente, « → arrêt + heure » et la durée. */
data class DetailStepRow(
    val lineCode: String,
    val boardStop: String,
    val boardTime: String,
    val boardTheoretical: Boolean,
    val alightStop: String?,
    val alightTime: String?,
    val alightTheoretical: Boolean,
    val rideText: String?,
    val description: String,
)

sealed interface DetailRow {
    data class Step(val row: DetailStepRow) : DetailRow

    /** « Correspondance : attente N min (marge M min comprise) ». */
    data class Transfer(val text: String, val description: String) : DetailRow
}

/** Ce que montre la zone centrale : les étapes, ou une ligne grisée (la mise en page reste la même). */
sealed interface DetailContent {
    data class Steps(val rows: List<DetailRow>) : DetailContent

    /** « Aucun départ » (fin de service). */
    data class NoDeparture(val text: String, val hint: String) : DetailContent

    /** « Arrêt non desservi » : erreur de saisie probable, distincte de la fin de service. */
    data class StopNotServed(val text: String, val hint: String) : DetailContent

    /** « Horaire incomplet » : la course du passage est absente de l'horaire (limité à une dizaine de courses). */
    data class IncompleteTimetable(val text: String, val hint: String) : DetailContent

    data class Invalid(val text: String) : DetailContent

    data class Unavailable(val text: String) : DetailContent
}

data class DetailFooter(
    /** « Départ 18:14 (dans 4 min) · trajet 43 min » (sans durée ni arrivée si l'étape n'a pas d'arrêt de descente). */
    val departureText: String,
    /** « Arrivée 18:57 » (en vert) ; `null` sans arrêt de descente. */
    val arrivalText: String?,
    val fastest: Boolean,
    val theoretical: Boolean,
    val description: String,
)

data class DetailNavButton(val label: String, val enabled: Boolean, val description: String)

data class TripDetailModel(
    val tabs: List<DetailTab>,
    val selectedIndex: Int,
    val content: DetailContent,
    val footer: DetailFooter?,
    val previous: DetailNavButton,
    val next: DetailNavButton,
)

/** Résout le départ choisi d'un itinéraire : celui de [selectedAt], sinon le premier à partir de cet instant, sinon le premier. */
fun resolveChain(result: ItineraryResult, selectedAt: Instant?): ChainOutcome.Complete? {
    val chains = result.completeChains
    if (chains.isEmpty()) return null
    if (selectedAt == null) return chains.first()
    return chains.firstOrNull { it.departureAt == selectedAt } ?: chains.firstOrNull { !it.departureAt.isBefore(selectedAt) } ?: chains.last()
}

/**
 * Modèle d'affichage du détail d'un trajet (specs/08 §3.3) : pur (aucun Android hors [Resources]), l'heure est fournie.
 * [result] doit déjà être réduit aux départs à venir ([dev.karmakat.tbmieux.domain.upcoming]).
 */
class TripDetailPresenter(resources: Resources) {
    private val res = resources
    private val texts = TripResultTexts(resources)

    fun present(
        trip: Trip,
        result: TripResult?,
        selectedItinerary: Int,
        selectedDepartures: Map<Int, Instant>,
        now: Instant,
    ): TripDetailModel {
        val count = trip.itineraries.size
        val selected = selectedItinerary.coerceIn(0, (count - 1).coerceAtLeast(0))
        val results: List<ItineraryResult?> = trip.itineraries.indices.map { result?.itineraries?.getOrNull(it) }
        val tabs = results.mapIndexed { index, r -> tab(index, r, result?.fastestIndex == index, index == selected) }

        val current = results.getOrNull(selected)
        val chain = current?.let { resolveChain(it, selectedDepartures[selected]) }
        val content = content(current, chain)
        val footer = chain?.let { footer(trip, selected, it, result?.fastestIndex == selected, now) }
        val previousChain = if (current != null && chain != null) current.previousOf(chain) else null
        val nextChain = if (current != null && chain != null) current.nextOf(chain) else null
        return TripDetailModel(tabs, selected, content, footer, previous(previousChain), next(nextChain))
    }

    private fun tab(index: Int, r: ItineraryResult?, fastest: Boolean, selected: Boolean): DetailTab {
        val number = index + 1
        val status = r?.status
        val first = r?.firstComplete
        val arrival = first?.takeIf { it.hasArrival }?.let { texts.clock(it.arrivalAt) }
        val base = when {
            r == null -> res.getString(R.string.trip_tab_description_none, number)
            status is ItineraryStatus.Unavailable -> res.getString(R.string.trip_tab_description_unavailable, number)
            status is ItineraryStatus.Invalid -> res.getString(R.string.trip_tab_description_invalid, number)
            first == null && status == ItineraryStatus.StopNotServed -> res.getString(R.string.trip_tab_description_stop_not_served, number)
            first == null && status == ItineraryStatus.IncompleteTimetable -> res.getString(R.string.trip_tab_description_incomplete, number)
            first == null -> res.getString(R.string.trip_tab_description_none, number)
            arrival != null -> res.getString(R.string.trip_tab_description, number, texts.spokenClock(first.arrivalAt))
            else -> res.getString(R.string.trip_tab_description_departure_only, number, texts.spokenClock(first.departureAt))
        }
        val description = if (fastest) res.getString(R.string.trip_tab_description_fastest, base) else base
        return DetailTab(number, arrival, fastest, selected, dimmed = first == null, description = description)
    }

    private fun content(r: ItineraryResult?, chain: ChainOutcome.Complete?): DetailContent {
        if (r == null) return DetailContent.NoDeparture(res.getString(R.string.trip_none_departure), res.getString(R.string.trip_none_departure_hint))
        if (chain != null) return DetailContent.Steps(rows(chain))
        return when (r.status) {
            is ItineraryStatus.Unavailable -> DetailContent.Unavailable(res.getString(R.string.trip_unavailable_itinerary))
            ItineraryStatus.Invalid -> DetailContent.Invalid(res.getString(R.string.trip_invalid_itinerary))
            ItineraryStatus.StopNotServed ->
                DetailContent.StopNotServed(res.getString(R.string.trip_stop_not_served), res.getString(R.string.trip_stop_not_served_hint))
            ItineraryStatus.IncompleteTimetable ->
                DetailContent.IncompleteTimetable(res.getString(R.string.trip_timetable_incomplete), res.getString(R.string.trip_timetable_incomplete_hint))
            else -> DetailContent.NoDeparture(res.getString(R.string.trip_none_departure), res.getString(R.string.trip_none_departure_hint))
        }
    }

    private fun rows(chain: ChainOutcome.Complete): List<DetailRow> = buildList {
        chain.legs.forEachIndexed { legIndex, leg ->
            leg.waitBefore?.let {
                val minutes = texts.wholeMinutes(chain.legs[legIndex - 1].alightAt, leg.boardAt)
                val text = if (leg.marginMinutes > 0) {
                    res.getString(R.string.trip_transfer, minutes, leg.marginMinutes)
                } else {
                    res.getString(R.string.trip_transfer_no_margin, minutes)
                }
                val spoken = if (leg.marginMinutes > 0) {
                    res.getString(R.string.trip_transfer_spoken, texts.spokenMinutes(minutes), texts.spokenMinutes(leg.marginMinutes))
                } else {
                    res.getString(R.string.trip_transfer_spoken_no_margin, texts.spokenMinutes(minutes))
                }
                add(DetailRow.Transfer(text, spoken))
            }
            add(DetailRow.Step(stepRow(leg)))
        }
    }

    private fun stepRow(leg: StepLeg): DetailStepRow {
        val step = leg.step
        val rideMinutes = texts.wholeMinutes(leg.boardAt, leg.alightAt)
        val spoken = buildString {
            append(res.getString(R.string.trip_step_spoken, leg.stepIndex + 1, step.lineCode, step.boardStopName, texts.spokenClock(leg.boardAt)))
            if (leg.hasArrival) {
                append(res.getString(R.string.trip_step_spoken_alight, step.alightStopName, texts.spokenClock(leg.alightAt), texts.spokenMinutes(rideMinutes)))
            }
            if (leg.isTheoretical) append(res.getString(R.string.trip_step_spoken_theoretical))
            append('.')
        }
        return DetailStepRow(
            lineCode = step.lineCode,
            boardStop = step.boardStopName,
            boardTime = texts.clock(leg.boardAt),
            boardTheoretical = !leg.boardRealtime,
            alightStop = step.alightStopName.takeIf { leg.hasArrival },
            alightTime = texts.clock(leg.alightAt).takeIf { leg.hasArrival },
            alightTheoretical = leg.hasArrival && !leg.alightRealtime,
            rideText = texts.minutes(rideMinutes).takeIf { leg.hasArrival },
            description = spoken,
        )
    }

    private fun footer(trip: Trip, itineraryIndex: Int, chain: ChainOutcome.Complete, fastest: Boolean, now: Instant): DetailFooter {
        val inText = texts.inMinutes(chain.departureAt, now)
        val duration = texts.wholeMinutes(chain.departureAt, chain.arrivalAt)
        val departure = res.getString(R.string.trip_footer_departure, texts.clock(chain.departureAt), inText) +
            if (chain.hasArrival) res.getString(R.string.trip_footer_duration, texts.minutes(duration)) else ""
        val arrival = if (chain.hasArrival) res.getString(R.string.trip_footer_arrival, texts.clock(chain.arrivalAt)) else null
        val spoken = texts.spokenItinerary(trip.name, itineraryIndex + 1, chain, fastest, now)
        return DetailFooter(departure, arrival, fastest, chain.hasTheoreticalTimes, spoken)
    }

    private fun previous(chain: ChainOutcome.Complete?): DetailNavButton {
        val label = res.getString(R.string.trip_nav_previous)
        return if (chain == null) {
            DetailNavButton(label, false, res.getString(R.string.trip_nav_previous_disabled))
        } else {
            DetailNavButton(label, true, res.getString(R.string.trip_nav_previous_description_time, texts.spokenClock(chain.departureAt)))
        }
    }

    private fun next(chain: ChainOutcome.Complete?): DetailNavButton =
        if (chain == null) {
            DetailNavButton(res.getString(R.string.trip_nav_none), false, res.getString(R.string.trip_nav_next_disabled))
        } else {
            DetailNavButton(
                res.getString(R.string.trip_nav_next, texts.clock(chain.departureAt)),
                true,
                res.getString(R.string.trip_nav_next_description, texts.spokenClock(chain.departureAt)),
            )
        }
}
