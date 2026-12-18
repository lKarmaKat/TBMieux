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
 * États vides, à distinguer à l'affichage (et en T4 : échec sans cache, échec avec cache précédent grisé, quai sans passage) :
 * - [unavailable] : aucun quai du groupe n'a jamais été lu (« Passages indisponibles », rien d'autre à montrer) ;
 * - [emptyReason] = [EmptyReason.NoDeparture] : donnée fraîche, tous les quais lus, rien d'annoncé pour ce sens (« Aucun passage prévu ») ;
 * - [emptyReason] = [EmptyReason.OutOfDate] : plus rien à montrer mais la donnée est périmée (passages échus) ou incomplète
 *   ([missingQuays]) : jamais « Aucun passage prévu », car ce serait annoncer une fin de service sans preuve ;
 * - [missingQuays] : au moins un quai attendu du groupe n'a pas de cache (échec de lecture sans cache précédent) ; les autres quais s'affichent.
 *   Un échec AVEC cache précédent apparaît simplement comme une donnée ancienne ([dimmed], [updatedAt]).
 *
 * @property departures au plus [STOP_ROW_MAX_DEPARTURES] passages, du plus proche au plus lointain.
 * @property emptyReason renseigné seulement si des données existent et qu'aucun passage n'est à montrer.
 * @property perturbation vrai si une perturbation affichable touche la ligne (point rouge sur la pastille).
 * @property dimmed vrai si la donnée a plus de 15 min (ligne grisée).
 * @property updatedAt heure « màj HH:mm » (Paris) à partir de 5 min d'âge (exactement 5 min inclus), `null` avant.
 */
data class StopRow(
    val couple: Couple,
    val departures: List<StopRowDeparture>,
    val emptyReason: EmptyReason?,
    val unavailable: Boolean,
    val missingQuays: Boolean,
    val perturbation: Boolean,
    val dimmed: Boolean,
    val updatedAt: LocalTime?,
)

/** Règle de retard de S3 (le formatter de l'interface y délègue) : temps réel et écart positif. */
fun DepartureDisplay.isLate(): Boolean = realTime && (deviationMinutes ?: 0) > 0

/**
 * Lignes d'une carte d'arrêt : une par couple de [couples] (dans cet ordre). [expectedQuays] : `stopPointRef` de tous les quais
 * du groupe ; [stops] : le cache réellement lu. L'âge retenu est celui de la donnée la plus ancienne (fraîcheur puis âge, donc
 * indépendant de l'ordre des quais ; un [expectedQuays] vide donne `missingQuays = false`). [alerts] et [alertsFetchedAt] suivent la règle commune [displayable] ; seules les
 * perturbations comptent. Les règles de temps sont celles de [DeparturePresenter] (`presentFavorite` pour les états vides).
 */
fun buildStopRows(
    couples: List<Couple>,
    expectedQuays: List<String>,
    stops: List<StopDepartures>,
    alerts: List<Alert>,
    alertsFetchedAt: Instant?,
    now: Instant,
    presenter: DeparturePresenter = DeparturePresenter(),
): List<StopRow> {
    val aged = stops.map { it to DataAge.of(it.responseAt, it.fetchedAt, now) }
    val (oldest, age) = aged.maxWithOrNull(compareBy({ it.second.freshness.ordinal }, { it.second.age })) ?: (null to null)
    val updatedAt = if (oldest != null && age != null && age.showClockTimes) {
        (oldest.responseAt ?: oldest.fetchedAt).atZone(ParisZone).toLocalTime().withSecond(0).withNano(0)
    } else {
        null
    }
    val missing = age != null && expectedQuays.any { ref -> stops.none { it.stopPointRef == ref } }
    val perturbed = alerts.displayable(now, alertsFetchedAt).filter { it.channel == AlertChannel.Perturbation }.map { it.lineRef }.toSet()
    val all = stops.flatMap { it.departures }
    return couples.map { couple ->
        val matching = all.filter { it.lineRef == couple.key.lineRef && it.directionRef == couple.key.directionRef }
        val departures = presenter.presentAll(
            matching,
            now,
            showClockTimes = age?.showClockTimes ?: false,
            limit = STOP_ROW_MAX_DEPARTURES,
        ).map { StopRowDeparture(it, it.isLate()) }
        val emptyReason = when {
            age == null || departures.isNotEmpty() -> null
            age.freshness == Freshness.Fresh && matching.isEmpty() && !missing -> EmptyReason.NoDeparture
            else -> EmptyReason.OutOfDate
        }
        StopRow(
            couple = couple,
            departures = departures,
            emptyReason = emptyReason,
            unavailable = age == null,
            missingQuays = missing,
            perturbation = couple.key.lineRef in perturbed,
            dimmed = age?.dimmed ?: false,
            updatedAt = updatedAt,
        )
    }
}
