package dev.karmakat.tbmieux.domain

import java.time.Instant
import java.time.LocalTime

/** Nombre maximal de passages montrés par ligne d'arrêt (specs/11 §4). */
const val STOP_ROW_MAX_DEPARTURES = 3

/** Un passage d'une ligne d'arrêt : [late] vrai pour l'horloge rouge (temps réel en retard d'au moins une minute, règle de S3). */
data class StopRowDeparture(val display: DepartureDisplay, val late: Boolean)

/**
 * Ligne de direction d'une carte d'arrêt, sans texte localisé ni couleur (la pastille de [Couple.line] prend sa couleur
 * officielle à l'affichage, comme les autres).
 *
 * @property departures au plus [STOP_ROW_MAX_DEPARTURES] passages, du plus proche au plus lointain.
 * @property noDeparture vrai si les données sont lues mais qu'aucun passage n'est annoncé (« Aucun passage prévu »).
 * @property unavailable vrai si aucune donnée n'a jamais été lue pour le groupe (« Passages indisponibles »).
 * @property perturbation vrai si une perturbation active touche la ligne (point rouge sur la pastille).
 * @property dimmed vrai si la donnée a plus de 15 min (ligne grisée).
 * @property updatedAt heure « màj HH:mm » (Paris), seulement pour une donnée de plus de 5 min.
 */
data class StopRow(
    val couple: Couple,
    val departures: List<StopRowDeparture>,
    val noDeparture: Boolean,
    val unavailable: Boolean,
    val perturbation: Boolean,
    val dimmed: Boolean,
    val updatedAt: LocalTime?,
)

/** Règle de retard de S3 (la même que `DepartureTextFormatter.isLate`) : temps réel et écart positif. */
fun DepartureDisplay.isLate(): Boolean = realTime && (deviationMinutes ?: 0) > 0

/**
 * Lignes d'une carte d'arrêt : une par couple de [couples] (dans cet ordre). [stops] est le cache de tous les quais du groupe ;
 * l'âge retenu est celui de la donnée la plus ancienne. [alerts] : messages de S4 ; seules les perturbations actives à [now]
 * sur la ligne comptent. Les règles de temps sont celles de [DeparturePresenter].
 */
fun buildStopRows(
    couples: List<Couple>,
    stops: List<StopDepartures>,
    alerts: List<Alert>,
    now: Instant,
    presenter: DeparturePresenter = DeparturePresenter(),
): List<StopRow> {
    val oldest = stops.maxByOrNull { DataAge.of(it.responseAt, it.fetchedAt, now).age }
    val age = oldest?.let { DataAge.of(it.responseAt, it.fetchedAt, now) }
    val updatedAt = if (oldest != null && age != null && age.showClockTimes) {
        (oldest.responseAt ?: oldest.fetchedAt).atZone(ParisZone).toLocalTime().withSecond(0).withNano(0)
    } else {
        null
    }
    val perturbed = alerts.active(now).filter { it.channel == AlertChannel.Perturbation }.map { it.lineRef }.toSet()
    val all = stops.flatMap { it.departures }
    return couples.map { couple ->
        val departures = presenter.presentAll(
            all.filter { it.lineRef == couple.key.lineRef && it.directionRef == couple.key.directionRef },
            now,
            showClockTimes = age?.showClockTimes ?: false,
            limit = STOP_ROW_MAX_DEPARTURES,
        ).map { StopRowDeparture(it, it.isLate()) }
        StopRow(
            couple = couple,
            departures = departures,
            noDeparture = age != null && departures.isEmpty(),
            unavailable = age == null,
            perturbation = couple.key.lineRef in perturbed,
            dimmed = age?.dimmed ?: false,
            updatedAt = updatedAt,
        )
    }
}
