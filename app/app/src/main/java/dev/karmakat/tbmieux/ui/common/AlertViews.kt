package dev.karmakat.tbmieux.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.AlertChannel
import dev.karmakat.tbmieux.domain.AlertLevel
import dev.karmakat.tbmieux.domain.details
import java.time.Instant

/** Icône par canal : avertissement pour une perturbation, information neutre sinon (jamais la couleur seule). */
fun alertIcon(channel: AlertChannel): ImageVector =
    if (channel == AlertChannel.Perturbation) Icons.Default.Warning else Icons.Default.Info

fun alertIcon(level: AlertLevel): ImageVector? = when (level) {
    AlertLevel.None -> null
    AlertLevel.Information -> Icons.Default.Info
    AlertLevel.Perturbation -> Icons.Default.Warning
}

/** Icône décorative du canal (le libellé texte voisin porte le sens). */
@Composable
fun AlertChannelIcon(channel: AlertChannel, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Icon(
        imageVector = alertIcon(channel),
        contentDescription = null,
        modifier = modifier.size(size),
        tint = if (channel == AlertChannel.Perturbation) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * Un message : canal (icône + libellé), texte court, fin de validité si connue, texte long dépliable.
 * TalkBack lit l'en-tête d'un seul bloc (« Perturbation, Déviation..., jusqu'au 31/12 ») puis le bouton « Voir le détail ».
 */
@Composable
fun AlertCard(
    alert: Alert,
    now: Instant,
    formatter: AlertTextFormatter,
    modifier: Modifier = Modifier,
    /** Codes des lignes concernées, pour une carte hors groupe de ligne (E4 groupé par message) ; `null` : pas de ligne affichée. */
    lineCodes: List<String>? = null,
) {
    var expanded by rememberSaveable(alert.id, alert.lineRef) { mutableStateOf(false) }
    val details = alert.details
    val perturbation = alert.channel == AlertChannel.Perturbation
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (perturbation) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (perturbation) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val spoken = formatter.description(alert, now) + (lineCodes?.let { ". " + formatter.linesSpoken(it) } ?: "")
            Column(modifier = Modifier.clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = alertIcon(alert.channel),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = formatter.channelLabel(alert.channel),
                        modifier = Modifier.padding(start = 8.dp),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(text = formatter.title(alert), style = MaterialTheme.typography.titleSmall)
                formatter.validUntil(alert, now)?.let { Text(text = it, style = MaterialTheme.typography.bodySmall) }
                lineCodes?.let { Text(text = formatter.linesText(it), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold) }
            }
            if (details != null) {
                if (expanded) Text(text = details, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                // Libellé complet (avec le titre du message), état replié/déplié et action : une seule cible pour TalkBack.
                val label = if (expanded) formatter.hideDetailsLabel(alert) else formatter.showDetailsLabel(alert)
                val state = formatter.expandedState(expanded)
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
                        contentDescription = label
                        stateDescription = state
                        role = Role.Button
                        onClick { expanded = !expanded; true }
                    },
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                    Text(stringResource(if (expanded) R.string.alert_hide_details else R.string.alert_show_details))
                }
            }
        }
    }
}

/** Titre de section, annoncé comme titre par TalkBack. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
}
