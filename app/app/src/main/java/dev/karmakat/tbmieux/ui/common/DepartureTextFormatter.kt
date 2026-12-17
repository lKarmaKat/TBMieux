package dev.karmakat.tbmieux.ui.common

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.AlertLevel
import dev.karmakat.tbmieux.domain.DataAge
import dev.karmakat.tbmieux.domain.DepartureDisplay
import dev.karmakat.tbmieux.domain.EmptyReason
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.FavoriteDepartures
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.RefreshProblem
import dev.karmakat.tbmieux.domain.TimeLabel
import dev.karmakat.tbmieux.domain.formatClock

/**
 * Textes (français, `strings.xml`) des passages. Sépare le texte de la logique de présentation du domaine,
 * pour que les widgets (S6) réutilisent les mêmes règles avec leurs propres écrans.
 */
class DepartureTextFormatter(private val resources: Resources) {
    private val alertFormatter = AlertTextFormatter(resources)

    /**
     * Texte court d'un passage : « 4 min », « À l'approche », « 14:32 ». L'horaire théorique seul ([isTheoretical]) donne
     * aussi « 14:32 » : c'est l'icône « pas de suivi » ([DepartureTimeView], widgets) qui le distingue, jamais un caractère.
     */
    fun short(departure: DepartureDisplay): String = when (val label = departure.label) {
        TimeLabel.Approaching -> resources.getString(R.string.departure_approaching)
        is TimeLabel.Minutes -> resources.getString(R.string.departure_minutes, label.minutes)
        is TimeLabel.Clock ->
            resources.getString(R.string.departure_clock, label.time.formatClock())
    }

    /** Vrai pour un horaire théorique seul (aucun suivi en temps réel) : à signaler par l'icône « pas de suivi ». */
    fun isTheoretical(departure: DepartureDisplay): Boolean = departure.label is TimeLabel.Clock && !departure.realTime

    /** Vrai pour « À l'approche » (moins d'une minute, temps réel ou non) : à signaler par l'icône bus + chevrons. */
    fun isApproaching(departure: DepartureDisplay): Boolean = departure.label == TimeLabel.Approaching

    /** Vrai pour un passage en temps réel en retard d'au moins 1 min : le widget l'affiche avec l'icône « retard » (l'heure montrée est déjà l'estimée). */
    fun isLate(departure: DepartureDisplay): Boolean = departure.realTime && (departure.deviationMinutes ?: 0) > 0

    /** « +2 min » (retard) ou « −1 min » (avance). */
    fun deviation(minutes: Int): String =
        if (minutes > 0) resources.getString(R.string.departure_late, minutes) else resources.getString(R.string.departure_early, -minutes)

    /** Variante lisible de l'écart de l'écran de détail : « 2 min de retard », « 1 min d'avance ». */
    fun deviationLong(minutes: Int): String =
        if (minutes > 0) {
            resources.getQuantityString(R.plurals.detail_row_late, minutes, minutes)
        } else {
            resources.getQuantityString(R.plurals.detail_row_early, -minutes, -minutes)
        }

    private fun spokenDeviation(minutes: Int): String =
        if (minutes > 0) {
            resources.getQuantityString(R.plurals.spoken_late, minutes, minutes)
        } else {
            resources.getQuantityString(R.plurals.spoken_early, -minutes, -minutes)
        }

    /**
     * Un passage à l'oral : « dans 4 minutes », « à l'approche », « à 14:32 », avec l'écart s'il y en a un.
     * @param first faux pour les passages suivants (« puis 12 minutes » plutôt que « puis dans 12 minutes »).
     */
    fun spoken(departure: DepartureDisplay, first: Boolean = true): String {
        val time = when (val label = departure.label) {
            TimeLabel.Approaching -> resources.getString(R.string.spoken_approaching)
            is TimeLabel.Minutes ->
                resources.getQuantityString(if (first) R.plurals.spoken_in_minutes else R.plurals.spoken_minutes, label.minutes, label.minutes)
            is TimeLabel.Clock ->
                if (departure.realTime) {
                    resources.getString(R.string.spoken_at_time, label.time.formatClock())
                } else {
                    resources.getString(R.string.spoken_theoretical_at, label.time.formatClock())
                }
        }
        return departure.deviationMinutes?.let { resources.getString(R.string.spoken_with_deviation, time, spokenDeviation(it)) } ?: time
    }

    /** « il y a 2 min », « il y a 3 h » ou « à l'instant ». */
    fun age(age: DataAge): String {
        val minutes = age.minutes.toInt()
        return when {
            minutes < 1 -> resources.getString(R.string.age_just_now)
            minutes < 60 -> resources.getQuantityString(R.plurals.age_minutes_ago, minutes, minutes)
            else -> (minutes / 60).let { resources.getQuantityString(R.plurals.age_hours_ago, it, it) }
        }
    }

    /** « màj il y a 2 min ». */
    fun updated(age: DataAge): String = resources.getString(R.string.data_updated, age(age))

    /** « mis à jour il y a 2 minutes » : lecture vocale de [updated] (sans l'abréviation « màj » ni « min »). */
    fun updatedSpoken(age: DataAge): String {
        val minutes = age.minutes.toInt()
        val spoken = when {
            minutes < 1 -> resources.getString(R.string.age_just_now)
            minutes < 60 -> resources.getQuantityString(R.plurals.age_minutes_ago_spoken, minutes, minutes)
            else -> (minutes / 60).let { resources.getQuantityString(R.plurals.age_hours_ago_spoken, it, it) }
        }
        return resources.getString(R.string.data_updated_spoken, spoken)
    }

    /** Bandeau non bloquant après une actualisation en échec ; [age] : donnée la plus ancienne conservée, si elle existe. */
    fun refreshProblem(problem: RefreshProblem, age: DataAge?): String = when {
        problem.partial -> resources.getString(R.string.refresh_problem_partial)
        problem.failure == RefreshFailure.Network && age != null -> resources.getString(R.string.refresh_problem_network, age(age))
        problem.failure == RefreshFailure.Network -> resources.getString(R.string.refresh_problem_network_no_data)
        age != null -> resources.getString(R.string.refresh_problem_server, age(age))
        else -> resources.getString(R.string.refresh_problem_server_no_data)
    }

    /** Texte affiché quand un favori n'a aucun passage à montrer. */
    fun emptyText(departures: FavoriteDepartures, unavailable: Boolean = false): String = when {
        !departures.hasData && unavailable -> resources.getString(R.string.departure_unavailable)
        !departures.hasData -> resources.getString(R.string.departure_no_data)
        departures.emptyReason == EmptyReason.OutOfDate -> resources.getString(R.string.departure_out_of_date)
        else -> resources.getString(R.string.departure_none)
    }

    /**
     * Description vocale complète d'un favori : « Ligne 1, Manège, direction Artigues Blancherie, prochain passage
     * dans 4 minutes, puis 12 minutes » ; avec [alertLevel] : « Ligne 1, Manège, direction ..., perturbation en cours,
     * prochain passage ... ».
     */
    fun favoriteDescription(
        favorite: Favorite,
        departures: FavoriteDepartures,
        alertLevel: AlertLevel = AlertLevel.None,
        unavailable: Boolean = false,
        /** Faux quand un en-tête « Données indisponibles » (région vive) est affiché : TalkBack ne doit pas le répéter sur chaque ligne. */
        announceUnavailable: Boolean = true,
    ): String {
        val parts = mutableListOf(
            resources.getString(R.string.favorites_item_description, favorite.lineCode, favorite.stopName, favorite.directionLabel),
        )
        if (favorite.obsolete) {
            parts += resources.getString(R.string.spoken_obsolete)
            return parts.joinToString(", ")
        }
        alertFormatter.levelSpoken(alertLevel)?.let { parts += it }
        if (departures.departures.isEmpty()) {
            val empty: String? = when {
                !departures.hasData && unavailable -> if (announceUnavailable) resources.getString(R.string.spoken_unavailable) else null
                !departures.hasData -> resources.getString(R.string.spoken_no_data)
                departures.emptyReason == EmptyReason.OutOfDate -> resources.getString(R.string.spoken_out_of_date)
                else -> resources.getString(R.string.spoken_none)
            }
            if (empty != null) parts += empty
        } else {
            departures.departures.forEachIndexed { index, departure ->
                val text = spoken(departure, first = index == 0)
                parts += resources.getString(if (index == 0) R.string.spoken_next else R.string.spoken_then, text)
            }
        }
        departures.age?.takeIf { it.dimmed }?.let { parts += resources.getString(R.string.spoken_data_age, age(it)) }
        if (departures.directionSuspect) parts += resources.getString(R.string.spoken_direction_suspect)
        return parts.joinToString(", ")
    }
}

/** Formateur lié à la langue courante (recréé si la configuration change). */
@Composable
fun rememberDepartureTextFormatter(): DepartureTextFormatter {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    return remember(configuration, context) { DepartureTextFormatter(context.resources) }
}
