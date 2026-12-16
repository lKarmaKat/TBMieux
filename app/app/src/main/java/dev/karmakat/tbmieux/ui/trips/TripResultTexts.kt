package dev.karmakat.tbmieux.ui.trips

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.ChainOutcome
import dev.karmakat.tbmieux.domain.ParisZone
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** Textes des heures et durées des résultats de trajets (détail et widget), fuseau Europe/Paris, depuis `strings.xml`. */
class TripResultTexts(private val resources: Resources) {

    /** « HH:mm ». */
    fun clock(at: Instant): String = at.atZone(ParisZone).format(HOURS)

    /** « 18 h 14 » pour TalkBack. */
    fun spokenClock(at: Instant): String {
        val local = at.atZone(ParisZone)
        return resources.getString(R.string.trip_spoken_time, local.hour, local.minute)
    }

    /** Minutes entières avant [at] (plancher), jamais négatives. */
    fun minutesUntil(at: Instant, now: Instant): Long = Duration.between(now, at).toMinutes().coerceAtLeast(0)

    /** « dans 4 min » ; « à l'approche » sous la minute (règle des passages, specs/03). */
    fun inMinutes(at: Instant, now: Instant): String {
        val minutes = minutesUntil(at, now)
        return if (minutes < 1) resources.getString(R.string.trip_in_less_than_minute) else resources.getString(R.string.trip_in_minutes, minutes.toInt())
    }

    fun spokenInMinutes(at: Instant, now: Instant): String {
        val minutes = minutesUntil(at, now)
        return if (minutes < 1) resources.getString(R.string.trip_spoken_approaching) else resources.getString(R.string.trip_spoken_in_minutes, spokenMinutes(minutes.toInt()))
    }

    /**
     * Minutes entières entre deux instants, calculées sur les heures AFFICHÉES : chaque heure est tronquée à la minute comme
     * « HH:mm » (18:14:50 → 18:14), donc 18:14 → 18:57 donne toujours 43 min, quelles que soient les secondes. Jamais négatif.
     */
    fun wholeMinutes(from: Instant, to: Instant): Int =
        Duration.between(from.truncatedTo(ChronoUnit.MINUTES), to.truncatedTo(ChronoUnit.MINUTES)).toMinutes().coerceAtLeast(0).toInt()

    /** « 43 min ». */
    fun minutes(count: Int): String = resources.getString(R.string.trip_minutes, count)

    /** « 43 minutes » pour TalkBack. */
    fun spokenMinutes(count: Int): String = resources.getQuantityString(R.plurals.trip_spoken_minutes, count, count)

    /**
     * Description TalkBack d'un itinéraire en un bloc (specs/08 §6) : « Retour maison, itinéraire 1, ligne A puis ligne 34, départ à
     * 18 h 14 dans 4 minutes, arrivée à 18 h 57, 43 minutes de trajet, le plus rapide. » Sans arrêt de descente : ni arrivée ni durée.
     */
    fun spokenItinerary(tripName: String, number: Int, chain: ChainOutcome.Complete, fastest: Boolean, now: Instant): String = buildString {
        val lines = chain.legs.map { it.step.lineCode }
            .joinToString(resources.getString(R.string.trip_spoken_lines_join)) { resources.getString(R.string.trip_spoken_lines_then, it) }
        append(resources.getString(R.string.trip_itinerary_spoken, tripName, number, lines))
        append(", ")
        append(resources.getString(R.string.trip_footer_spoken, spokenClock(chain.departureAt), spokenInMinutes(chain.departureAt, now)))
        if (chain.hasArrival) {
            append(
                resources.getString(
                    R.string.trip_footer_spoken_arrival,
                    spokenClock(chain.arrivalAt),
                    spokenMinutes(wholeMinutes(chain.departureAt, chain.arrivalAt)),
                ),
            )
        }
        if (fastest) append(resources.getString(R.string.trip_footer_spoken_fastest))
        if (chain.hasTheoreticalTimes) append(resources.getString(R.string.trip_step_spoken_theoretical))
        append('.')
    }

    private companion object {
        val HOURS: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}

@Composable
fun rememberTripResultTexts(): TripResultTexts {
    val context = LocalContext.current
    return remember(context) { TripResultTexts(context.resources) }
}
