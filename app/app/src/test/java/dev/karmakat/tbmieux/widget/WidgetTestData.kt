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

    fun favorite(alert: AlertLevel = AlertLevel.None, id: Long = 42) = WidgetFavorite(id, "1", "Manège", "ARTIGUES BLANCHERIE", alert)

    /** Donnée de [ageSeconds] s, premier passage dans [inMinutes] min (avec [late] min de retard sur l'horaire théorique). */
    fun data(
        ageSeconds: Long = 30,
        inMinutes: Long = 4,
        late: Long = 0,
        realTime: Boolean = true,
        alert: AlertLevel = AlertLevel.None,
        showClockTimes: Boolean = ageSeconds >= 300,
    ): WidgetState.Data {
        val target = now.plus(Duration.ofMinutes(inMinutes))
        val departure = Departure(
            "L1", "0", null, "J1",
            expectedAt = target.takeIf { realTime },
            aimedAt = target.minus(Duration.ofMinutes(late)),
        )
        val age = DataAge.of(now.minusSeconds(ageSeconds), now)
        val shown = DeparturePresenter().presentAll(listOf(departure), now, showClockTimes = showClockTimes, limit = 2)
        val mode = when {
            ageSeconds < 300 -> WidgetTimeMode.Minutes
            ageSeconds <= 900 -> WidgetTimeMode.Hours
            else -> WidgetTimeMode.Dimmed
        }
        return WidgetState.Data(favorite(alert), shown, mode, age, LocalTime.of(13, 0).minusSeconds(ageSeconds).withSecond(0))
    }
}
