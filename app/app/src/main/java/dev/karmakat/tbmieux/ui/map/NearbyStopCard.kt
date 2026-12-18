package dev.karmakat.tbmieux.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.EmptyReason
import dev.karmakat.tbmieux.domain.NearbyGroup
import dev.karmakat.tbmieux.domain.RouteColors
import dev.karmakat.tbmieux.domain.StopRow
import dev.karmakat.tbmieux.domain.StopRowDeparture
import dev.karmakat.tbmieux.domain.formatClock
import dev.karmakat.tbmieux.ui.common.DepartureTextFormatter
import dev.karmakat.tbmieux.ui.common.DepartureTimeView
import dev.karmakat.tbmieux.ui.common.LineBadge
import dev.karmakat.tbmieux.ui.common.rememberDepartureTextFormatter

fun mapNearbyRefreshTag(groupRef: String) = "map_nearby_refresh_$groupRef"

fun mapNearbyPassageTag(groupRef: String, key: CoupleKey, index: Int) = "map_nearby_passage_${groupRef}_${key.lineRef}_${key.directionRef}_$index"

fun mapNearbyRowTag(groupRef: String, key: CoupleKey) = "map_nearby_row_${groupRef}_${key.lineRef}_${key.directionRef}"

/** Libellé d'un passage touchable : « Ouvrir le détail de la course, ligne 34 vers Mérignac Les Pins, dans 4 minutes ». */
private fun passageLabel(row: StopRow, departure: StopRowDeparture, formatter: DepartureTextFormatter, res: android.content.res.Resources): String =
    res.getString(R.string.map_stop_open_course_description, row.couple.line.code, row.couple.spokenLabel ?: row.couple.label, formatter.spoken(departure.display))

/** Libellé vocal d'une ligne d'arrêt : « Ligne 34 vers Mérignac Les Pins : 4 minutes, puis 11 minutes. » */
private fun spokenRow(row: StopRow, pending: Boolean, formatter: DepartureTextFormatter, res: android.content.res.Resources): String {
    val label = row.couple.spokenLabel ?: row.couple.label
    val body = when {
        row.unavailable && pending -> res.getString(R.string.map_stop_spoken_loading)
        row.unavailable -> res.getString(R.string.map_stop_spoken_unavailable)
        row.departures.isNotEmpty() ->
            row.departures.mapIndexed { i, d -> formatter.spoken(d.display, first = i == 0) }.reduce { a, b -> res.getString(R.string.map_stop_spoken_then, a, b) }
        row.emptyReason == EmptyReason.NoDeparture -> res.getString(R.string.map_stop_spoken_none)
        else -> res.getString(R.string.map_stop_spoken_old)
    }
    val parts = mutableListOf(res.getString(R.string.map_stop_spoken_row, row.couple.line.code, label, body))
    if (row.missingQuays) parts += res.getString(R.string.map_stop_spoken_missing)
    if (row.perturbation) parts += res.getString(R.string.map_stop_spoken_perturbation)
    row.updatedAt?.let { parts += res.getString(R.string.map_stop_spoken_updated, it.formatClock()) }
    return parts.joinToString(" ")
}

/**
 * Carte d'un arrêt (groupe de quais de même nom) du volet « Proches » (specs/11 §4) : nom et distance du quai le plus proche, puis
 * une ligne par direction ([rows], vide tant que rien n'est lu : seul le nom et la distance sont montrés, sans texte d'erreur).
 * Un seul élément TalkBack (spec §6) ; le toucher de la carte ouvre la fiche du quai le plus proche. Le toucher d'un passage
 * (détail de la course) et le bouton ↻ viennent en T6 et T7 : ils n'ont aucun effet ici.
 */
@Composable
fun NearbyStopCard(
    group: NearbyGroup,
    rows: List<StopRow>,
    colors: Map<String, RouteColors>,
    onOpen: () -> Unit,
    pending: Boolean = false,
    onOpenPassage: (StopRow, StopRowDeparture) -> Unit = { _, _ -> },
    /** ↻ du groupe (C7 T7) ; [refreshing] : actualisation en cours, bouton inactif. */
    onRefresh: () -> Unit = {},
    refreshing: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val formatter = rememberDepartureTextFormatter()
    val res = androidx.compose.ui.platform.LocalContext.current.resources
    val description = if (rows.isEmpty()) {
        stringResource(R.string.map_nearby_description, group.name, group.distanceMeters, group.lines.joinToString(", ") { it.code })
    } else {
        (listOf(res.getString(R.string.map_stop_spoken_head, group.name, group.distanceMeters)) + rows.map { spokenRow(it, pending, formatter, res) }).joinToString(" ")
    }
    val refreshLabel = stringResource(R.string.map_stop_refresh, group.name)
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag(mapNearbyTag(group.stopPointRef))
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onOpen)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick { onOpen(); true }
                // TalkBack ne voit que la carte : chaque passage y est une action (spec 11 §6).
                customActions = rows.flatMap { r ->
                    r.departures.map { d ->
                        CustomAccessibilityAction(passageLabel(r, d, formatter, res)) { onOpenPassage(r, d); true }
                    }
                } + listOfNotNull(
                    // Toujours la dernière ; absente pendant l'actualisation (elle ne ferait rien).
                    CustomAccessibilityAction(refreshLabel) { onRefresh(); true }.takeIf { !refreshing },
                )
            },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(group.name, Modifier.weight(1f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.map_nearby_distance, group.distanceMeters), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // 32 dp (spec 11 §4) ; TalkBack passe par l'action personnalisée de la carte, ce bouton sert aux autres services et aux tests.
                Box(
                    Modifier.size(32.dp).testTag(mapNearbyRefreshTag(group.stopPointRef)).clip(CircleShape)
                        .clickable(enabled = !refreshing, onClick = onRefresh)
                        .clearAndSetSemantics {
                            contentDescription = refreshLabel
                            role = Role.Button
                            if (refreshing) disabled() else onClick(label = refreshLabel) { onRefresh(); true }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (refreshing) {
                        androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = null, Modifier.size(20.dp))
                    }
                }
            }
            if (rows.isEmpty() && pending) Text(stringResource(R.string.map_stop_loading), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            rows.forEachIndexed { index, row ->
                if (index > 0) androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                StopRowView(group, row, colors, pending, onOpenPassage)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StopRowView(group: NearbyGroup, row: StopRow, colors: Map<String, RouteColors>, pending: Boolean, onOpenPassage: (StopRow, StopRowDeparture) -> Unit) {
    val formatter = rememberDepartureTextFormatter()
    Column(Modifier.fillMaxWidth().alpha(if (row.dimmed) 0.5f else 1f).testTag(mapNearbyRowTag(group.stopPointRef, row.couple.key))) {
        Text(
            stringResource(R.string.map_stop_direction, row.couple.label),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        // À grande police, la rangée passe à la ligne au lieu de déborder.
        FlowRow(verticalArrangement = Arrangement.spacedBy(2.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.align(Alignment.CenterVertically)) {
                LineBadge(row.couple.line.code, official = colors[row.couple.key.lineRef])
                if (row.perturbation) {
                    Box(Modifier.align(Alignment.TopEnd).size(10.dp).background(MaterialTheme.colorScheme.error, CircleShape).testTag(mapNearbyRowTag(group.stopPointRef, row.couple.key) + "_perturbation"))
                }
            }
            FlowRow(Modifier.align(Alignment.CenterVertically), verticalArrangement = Arrangement.spacedBy(2.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    row.unavailable && pending -> Text(stringResource(R.string.map_stop_loading), style = MaterialTheme.typography.bodyMedium)
                    row.unavailable -> Text(stringResource(R.string.map_stop_unavailable), style = MaterialTheme.typography.bodyMedium)
                    row.departures.isNotEmpty() -> row.departures.forEachIndexed { i, d ->
                        val res = androidx.compose.ui.platform.LocalContext.current.resources
                        val passageDescription = passageLabel(row, d, formatter, res)
                        val openLabel = stringResource(R.string.map_stop_open_course)
                        // Cible d'au moins 48 dp, ondulation arrondie ; sémantique propre (bouton « Ouvrir la course ») pour les tests et
                        // les services d'accessibilité qui descendent dans la carte ; TalkBack passe aussi par les actions de la carte.
                        Row(
                            Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag(mapNearbyPassageTag(group.stopPointRef, row.couple.key, i))
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onOpenPassage(row, d) }
                                .clearAndSetSemantics {
                                    contentDescription = passageDescription
                                    role = Role.Button
                                    onClick(label = openLabel) { onOpenPassage(row, d); true }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (d.late) {
                                Icon(painterResource(R.drawable.ic_widget_late), contentDescription = null, Modifier.size(if (i == 0) 18.dp else 14.dp), tint = MaterialTheme.colorScheme.error)
                            }
                            DepartureTimeView(
                                d.display,
                                formatter,
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = if (i == 0) 20.sp else 15.sp),
                                fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                    row.emptyReason == EmptyReason.NoDeparture -> Text(stringResource(R.string.departure_none), style = MaterialTheme.typography.bodyMedium)
                    else -> Text(stringResource(R.string.map_stop_old_data), style = MaterialTheme.typography.bodyMedium)
                }
            }
            row.updatedAt?.let {
                Text(stringResource(R.string.map_stop_updated_at, it.formatClock()), Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (row.missingQuays && !row.unavailable) {
            Text(stringResource(R.string.map_stop_missing_quay), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
