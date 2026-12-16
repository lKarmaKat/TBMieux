package dev.karmakat.tbmieux.ui.trips

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.ParisZone
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeFormatter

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

    /** « 43 min ». */
    fun minutes(count: Int): String = resources.getString(R.string.trip_minutes, count)

    /** « 43 minutes » pour TalkBack. */
    fun spokenMinutes(count: Int): String = resources.getQuantityString(R.plurals.trip_spoken_minutes, count, count)

    fun resources(): Resources = resources

    private companion object {
        val HOURS: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}

@Composable
fun rememberTripResultTexts(): TripResultTexts {
    val context = LocalContext.current
    return remember(context) { TripResultTexts(context.resources) }
}

/** Minutes entières d'une durée, arrondies au-dessus de 30 s (durée affichée « 43 min »). */
fun Duration.wholeMinutes(): Int = ((seconds + 30) / 60).toInt()
