package dev.karmakat.tbmieux.ui.trips

import android.content.res.Resources
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.Step
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.domain.TripResult
import java.time.Instant

/** Heure de passage d'une étape à son arrêt de montée ; [used] = le bus que l'itinéraire choisi emprunte. */
data class BusChip(val text: String, val theoretical: Boolean, val used: Boolean, val description: String)

/**
 * Ligne d'étape de la feuille de la carte. [detail] porte les heures de montée et de descente du départ choisi (comme le détail du
 * trajet) ; `null` quand l'itinéraire n'a aucun départ : la ligne montre alors seulement les arrêts.
 */
data class MapStepRow(
    val index: Int,
    val lineCode: String,
    val boardStop: String,
    val alightStop: String?,
    val detail: DetailStepRow?,
    val buses: List<BusChip>,
    val selected: Boolean,
    val description: String,
)

sealed interface MapRow {
    data class Step(val row: MapStepRow) : MapRow

    data class Transfer(val text: String, val description: String) : MapRow
}

/** Feuille du bas de la carte d'un trajet : le détail de 08 (onglets, pied, ‹ ›) et les étapes avec leurs prochains bus. */
data class TripMapSheetModel(val base: TripDetailModel, val rows: List<MapRow>)

/**
 * Modèle d'affichage de la feuille de la carte (specs/09 §3.5). Réutilise [TripDetailPresenter] (onglets, pied, ‹ ›, étapes et
 * correspondances du départ choisi : aucun calcul de trajet n'est dupliqué) et y ajoute, par étape, les prochains bus : les montées
 * des départs calculés par `TripCalculator` (le bus du départ choisi est repéré).
 */
class TripMapPresenter(resources: Resources) {
    private val res = resources
    private val texts = TripResultTexts(resources)
    private val detail = TripDetailPresenter(resources)

    fun present(
        trip: Trip,
        result: TripResult?,
        selectedItinerary: Int,
        selectedDepartures: Map<Int, Instant>,
        selectedStep: Int?,
        now: Instant,
    ): TripMapSheetModel {
        val base = detail.present(trip, result, selectedItinerary, selectedDepartures, now)
        val index = base.selectedIndex
        val steps = trip.itineraries.getOrNull(index)?.steps.orEmpty()
        val itineraryResult = result?.itineraries?.getOrNull(index)
        val chosen = itineraryResult?.let { resolveChain(it, selectedDepartures[index]) }
        val detailRows = (base.content as? DetailContent.Steps)?.rows.orEmpty()
        val rows = ArrayList<MapRow>()
        var stepCounter = 0
        for (row in detailRows) {
            when (row) {
                is DetailRow.Transfer -> rows += MapRow.Transfer(row.text, row.description)
                is DetailRow.Step -> {
                    val step = steps.getOrNull(stepCounter) ?: continue
                    rows += MapRow.Step(stepRow(stepCounter, step, row.row, itineraryResult, chosen, selectedStep))
                    stepCounter++
                }
            }
        }
        // Sans départ calculé : les étapes sont quand même listées (arrêts seulement), on peut les toucher.
        while (stepCounter < steps.size) {
            rows += MapRow.Step(stepRow(stepCounter, steps[stepCounter], null, itineraryResult, chosen, selectedStep))
            stepCounter++
        }
        return TripMapSheetModel(base, rows)
    }

    private fun stepRow(
        index: Int,
        step: Step,
        row: DetailStepRow?,
        itineraryResult: dev.karmakat.tbmieux.domain.ItineraryResult?,
        chosen: dev.karmakat.tbmieux.domain.ChainOutcome.Complete?,
        selectedStep: Int?,
    ): MapStepRow {
        val usedAt = chosen?.legs?.getOrNull(index)?.boardAt
        val legs = itineraryResult?.completeChains.orEmpty().mapNotNull { it.legs.getOrNull(index) }
        val buses = legs.distinctBy { it.boardAt }.sortedBy { it.boardAt }.take(MAX_BUSES).map { leg ->
            val used = leg.boardAt == usedAt
            val spokenTime = texts.spokenClock(leg.boardAt)
            val spoken = buildString {
                append(res.getString(R.string.trip_map_bus_description, spokenTime))
                if (used) append(res.getString(R.string.trip_map_bus_used))
                if (!leg.boardRealtime) append(res.getString(R.string.trip_step_spoken_theoretical))
            }
            BusChip(texts.clock(leg.boardAt), theoretical = !leg.boardRealtime, used = used, description = spoken)
        }
        val alight = step.alightStopName.takeIf { step.hasAlight }
        val spoken = row?.description ?: if (alight != null) {
            res.getString(R.string.trip_map_step_spoken_stops, index + 1, step.lineCode, step.boardStopName, alight)
        } else {
            res.getString(R.string.trip_map_step_spoken_board, index + 1, step.lineCode, step.boardStopName)
        }
        return MapStepRow(
            index = index,
            lineCode = step.lineCode,
            boardStop = step.boardStopName,
            alightStop = alight,
            detail = row,
            buses = buses,
            selected = selectedStep == index,
            description = spoken + buses.joinToString(prefix = if (buses.isEmpty()) "" else " ", separator = ", ") { it.description },
        )
    }

    private companion object {
        const val MAX_BUSES = 4
    }
}
