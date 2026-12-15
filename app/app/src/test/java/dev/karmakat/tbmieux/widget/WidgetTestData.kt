package dev.karmakat.tbmieux.widget

import dev.karmakat.tbmieux.domain.AlertLevel
import dev.karmakat.tbmieux.domain.DataAge
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DeparturePresenter
import dev.karmakat.tbmieux.domain.WidgetFavorite
import dev.karmakat.tbmieux.domain.WidgetState
import dev.karmakat.tbmieux.domain.WidgetTimeMode
import java.time.Duration
import java.time.Instant
import java.time.LocalTime

/** Données communes des tests du widget : « maintenant » = 12:00 UTC = 13:00 à Paris (hiver). */
object WidgetTestData {
    val now: Instant = Instant.parse("2026-12-15T12:00:00Z")

    fun favorite(alert: AlertLevel = AlertLevel.None, id: Long = 42, line: String = "1", stop: String = "Manège", direction: String = "ARTIGUES BLANCHERIE") =
        WidgetFavorite(id, line, stop, direction, alert)

    /** Donnée de [ageSeconds] s, premier passage dans [inMinutes] min (avec [late] min de retard sur l'horaire théorique). */
    fun data(
        ageSeconds: Long = 30,
        inMinutes: Long = 4,
        late: Long = 0,
        realTime: Boolean = true,
        alert: AlertLevel = AlertLevel.None,
        showClockTimes: Boolean = ageSeconds >= 300,
        favorite: WidgetFavorite = favorite(alert),
        thenInMinutes: Long? = null,
    ): WidgetState.Data {
        val target = now.plus(Duration.ofMinutes(inMinutes))
        val departure = Departure(
            "L1", "0", null, "J1",
            expectedAt = target.takeIf { realTime },
            aimedAt = target.minus(Duration.ofMinutes(late)),
        )
        val second = thenInMinutes?.let { then ->
            val at = now.plus(Duration.ofMinutes(then))
            Departure("L1", "0", null, "J2", expectedAt = at, aimedAt = at)
        }
        val age = DataAge.of(now.minusSeconds(ageSeconds), now)
        val shown = DeparturePresenter().presentAll(listOfNotNull(departure, second), now, showClockTimes = showClockTimes, limit = 2)
        val mode = when {
            ageSeconds < 300 -> WidgetTimeMode.Minutes
            ageSeconds <= 900 -> WidgetTimeMode.Hours
            else -> WidgetTimeMode.Dimmed
        }
        return WidgetState.Data(favorite, shown, mode, age, LocalTime.of(13, 0).minusSeconds(ageSeconds).withSecond(0))
    }
}
