package dev.karmakat.tbmieux.ui.trips

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.END_OF_DAY
import dev.karmakat.tbmieux.domain.Trip
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Textes des trajets construits depuis `strings.xml` (jours, plage, récapitulatif). */
class TripTexts(private val resources: Resources) {
    private val dayNames = resources.getStringArray(R.array.trip_day_names)
    private val dayInitials = resources.getStringArray(R.array.trip_day_initials)

    fun dayName(day: DayOfWeek): String = dayNames[day.value - 1]

    fun dayInitial(day: DayOfWeek): String = dayInitials[day.value - 1]

    /** « HH:mm », ou « 24:00 » pour la fin de journée. */
    fun time(time: LocalTime): String = if (time == END_OF_DAY) resources.getString(R.string.trip_time_end_of_day) else time.format(HOURS)

    /**
     * « tous les jours », « du lundi au vendredi » (trois jours consécutifs ou plus), sinon « lundi, mardi et jeudi ».
     * Vide si aucun jour.
     */
    fun days(days: Set<DayOfWeek>): String {
        val sorted = DayOfWeek.entries.filter { it in days }
        return when {
            sorted.isEmpty() -> ""
            sorted.size == 7 -> resources.getString(R.string.trip_days_all)
            sorted.size >= 3 && sorted.last().value - sorted.first().value == sorted.size - 1 ->
                resources.getString(R.string.trip_days_from_to, dayName(sorted.first()), dayName(sorted.last()))
            sorted.size == 1 -> dayName(sorted.first())
            else -> sorted.dropLast(1).joinToString(resources.getString(R.string.trip_list_separator)) { dayName(it) } +
                " " + resources.getString(R.string.trip_days_and) + " " + dayName(sorted.last())
        }
    }

    /** Phrase récapitulative de l'écran d'édition ; message d'aide quand la plage est refusée. */
    fun rangeSummary(range: ActivationRange): String = when (range.error) {
        dev.karmakat.tbmieux.domain.RangeError.NoDay -> resources.getString(R.string.trip_range_summary_no_day)
        dev.karmakat.tbmieux.domain.RangeError.StartNotBeforeEnd -> resources.getString(R.string.trip_range_summary_bad_hours)
        null -> resources.getString(R.string.trip_range_summary, days(range.days), time(range.start), time(range.end))
    }

    /** Jours et plage d'une carte de la liste. */
    fun cardRange(trip: Trip): String {
        val range = trip.range ?: return resources.getString(R.string.trip_days_all)
        return resources.getString(R.string.trips_card_range, days(range.days), time(range.start), time(range.end))
    }

    /** Codes de ligne distincts d'un itinéraire, dans l'ordre des étapes. */
    fun lineCodes(trip: Trip): List<List<String>> = trip.itineraries.map { itinerary -> itinerary.steps.map { it.lineCode }.distinct() }

    private companion object {
        val HOURS: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}

@Composable
fun rememberTripTexts(): TripTexts {
    val context = LocalContext.current
    return remember(context) { TripTexts(context.resources) }
}
