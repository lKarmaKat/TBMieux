package dev.karmakat.tbmieux.ui.common

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.AlertChannel
import dev.karmakat.tbmieux.domain.AlertLevel
import dev.karmakat.tbmieux.domain.DataAge
import dev.karmakat.tbmieux.domain.ParisZone
import dev.karmakat.tbmieux.domain.title
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Textes (français, `strings.xml`) des perturbations et informations. */
class AlertTextFormatter(private val resources: Resources) {
    // Paresseux : DepartureTextFormatter construit lui-même un AlertTextFormatter.
    private val departureFormatter by lazy { DepartureTextFormatter(resources) }

    /** « Messages mis à jour il y a 20 min » (affiché grisé quand les messages ont plus de 15 min). */
    fun messagesUpdated(age: DataAge): String = resources.getString(R.string.alerts_messages_updated, departureFormatter.age(age))

    /** Lecture vocale de [messagesUpdated] : « messages, mis à jour il y a 20 minutes ». */
    fun messagesUpdatedSpoken(age: DataAge): String =
        resources.getString(R.string.alerts_messages_updated_spoken, departureFormatter.updatedSpoken(age))

    /** « Aucune perturbation connue (dernière mise à jour il y a 20 min). » : le « rien à signaler » d'une donnée ancienne. */
    fun noneKnownStale(age: DataAge): String = resources.getString(R.string.detail_alerts_none_stale, departureFormatter.age(age))

    /** « Lignes : 1, 7, 460 (+60) » : au plus [MAX_LINE_CODES] codes, puis le nombre de lignes restantes. */
    fun linesText(codes: List<String>): String {
        val shown = codes.take(MAX_LINE_CODES).joinToString(", ")
        val more = codes.size - MAX_LINE_CODES
        return resources.getString(R.string.alerts_lines, if (more > 0) resources.getString(R.string.alerts_lines_more, shown, more) else shown)
    }

    /** Lecture vocale de [linesText] : « Lignes 1, 7, 460 et 60 autres lignes ». */
    fun linesSpoken(codes: List<String>): String {
        val shown = codes.take(MAX_LINE_CODES).joinToString(", ")
        val more = codes.size - MAX_LINE_CODES
        return if (more > 0) {
            resources.getString(R.string.alerts_lines_spoken, resources.getQuantityString(R.plurals.alerts_lines_more_spoken, more, shown, more))
        } else {
            resources.getString(R.string.alerts_lines_spoken, shown)
        }
    }

    fun showDetailsLabel(alert: Alert): String = resources.getString(R.string.alert_show_details_for, title(alert))

    fun hideDetailsLabel(alert: Alert): String = resources.getString(R.string.alert_hide_details_for, title(alert))

    fun expandedState(expanded: Boolean): String =
        resources.getString(if (expanded) R.string.alert_state_expanded else R.string.alert_state_collapsed)

    fun channelLabel(channel: AlertChannel): String = resources.getString(
        if (channel == AlertChannel.Perturbation) R.string.alert_channel_perturbation else R.string.alert_channel_information,
    )

    /** « jusqu'au 31/12 » (« jusqu'au 01/01/2027 » si l'année diffère de celle de [now]) ; `null` si la fin est inconnue. */
    fun validUntil(alert: Alert, now: Instant): String? {
        val end = alert.validUntil ?: return null
        val sameYear = end.atZone(ParisZone).year == now.atZone(ParisZone).year
        val formatter = DateTimeFormatter.ofPattern(if (sameYear) "dd/MM" else "dd/MM/yyyy", Locale.FRANCE).withZone(ParisZone)
        return resources.getString(R.string.alert_valid_until, formatter.format(end))
    }

    /** Texte affiché pour le titre d'un message : le texte court, à défaut le début du texte long. */
    fun title(alert: Alert): String = alert.title ?: resources.getString(R.string.alert_no_text)

    /** Lecture vocale de l'en-tête d'un message : « Perturbation, Déviation secteur Paludate, jusqu'au 31/12 ». */
    fun description(alert: Alert, now: Instant): String {
        val channel = channelLabel(alert.channel)
        val title = title(alert)
        val validity = validUntil(alert, now)
        return if (validity == null) {
            resources.getString(R.string.alert_description, channel, title)
        } else {
            resources.getString(R.string.alert_description_valid, channel, title, validity)
        }
    }

    /** Ajout à la description vocale d'un favori : « perturbation en cours » / « information en cours » ; `null` si rien. */
    fun levelSpoken(level: AlertLevel): String? = when (level) {
        AlertLevel.None -> null
        AlertLevel.Information -> resources.getString(R.string.spoken_alert_information)
        AlertLevel.Perturbation -> resources.getString(R.string.spoken_alert_perturbation)
    }

    /** Description de l'action « Perturbations » de la barre supérieure, avec le compteur s'il y en a. */
    fun actionDescription(perturbationCount: Int): String =
        if (perturbationCount > 0) {
            resources.getQuantityString(R.plurals.favorites_alerts_action_count, perturbationCount, perturbationCount)
        } else {
            resources.getString(R.string.favorites_alerts_action)
        }

    private companion object {
        const val MAX_LINE_CODES = 3
    }
}

@Composable
fun rememberAlertTextFormatter(): AlertTextFormatter {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    return remember(configuration, context) { AlertTextFormatter(context.resources) }
}
