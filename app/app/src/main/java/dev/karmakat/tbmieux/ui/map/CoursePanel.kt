package dev.karmakat.tbmieux.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.CourseView
import dev.karmakat.tbmieux.domain.MapUiState
import dev.karmakat.tbmieux.domain.StopSheet
import dev.karmakat.tbmieux.domain.lineBadgeColors
import dev.karmakat.tbmieux.domain.serviceClock
import dev.karmakat.tbmieux.ui.common.LineBadge

const val COURSE_PANEL_TAG = "course_panel"
const val COURSE_BACK_TAG = "course_back"
const val COURSE_STATUS_TAG = "course_status"
const val COURSE_ADD_TRIP_TAG = "course_add_trip"

fun courseStopTag(index: Int) = "course_stop_$index"

/**
 * Détail d'une course (specs/09 §3.4) : arrêts et heures THÉORIQUES, arrêt de montée marqué ; le tracé est sur la carte, au-dessus.
 * « Ajouter à un trajet » ([onAddToTrip], absent en mode « choisir un arrêt ») ouvre un nouveau trajet dont la première étape est
 * préremplie : montée = arrêt de la fiche, ligne et sens du couple affiché.
 */
@Composable
fun CoursePanel(state: MapUiState, sheet: StopSheet, course: CourseView, maxHeight: Dp, onBack: () -> Unit, onAddToTrip: (() -> Unit)? = null) {
    val couple = sheet.selectedCouple
    val official = couple?.let { state.colors[it.key.lineRef] }
    val lineColor = couple?.let { lineBadgeColors(official, it.line.code) }
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val accent = lineColor?.forTheme(dark)?.background?.let(::Color) ?: MaterialTheme.colorScheme.primary
    val detail = course.detail
    val boardingTime = (detail?.boarding?.seconds ?: course.passage.secondsOfDay).serviceClock()
    val terminus = detail?.terminus?.takeIf { it.isNotEmpty() } ?: course.passage.terminus
    Surface(
        Modifier.fillMaxWidth().heightIn(max = maxHeight).testTag(COURSE_PANEL_TAG),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        tonalElevation = 8.dp,
        shadowElevation = 8.dp,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, Modifier.size(48.dp).testTag(COURSE_BACK_TAG)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.course_back))
                }
                if (couple != null) LineBadge(couple.line.code, official = official)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        stringResource(R.string.course_title, boardingTime),
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(stringResource(R.string.course_subtitle, terminus), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (onAddToTrip != null && couple != null) {
                val addDescription = stringResource(R.string.course_add_trip_description, couple.line.code, couple.spokenLabel ?: couple.label)
                OutlinedButton(
                    onClick = onAddToTrip,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).defaultMinSize(minHeight = 48.dp).testTag(COURSE_ADD_TRIP_TAG)
                        .semantics { contentDescription = addDescription },
                ) { Text(stringResource(R.string.course_add_trip)) }
            }
            when {
                course.loading -> Status(stringResource(R.string.course_loading))
                detail == null || course.unavailable -> Status(stringResource(R.string.course_unavailable))
                else -> {
                    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                        detail.stops.forEachIndexed { index, stop ->
                            val boarding = index == detail.boardingIndex
                            val time = stop.seconds.serviceClock()
                            val description = stringResource(if (boarding) R.string.course_boarding_description else R.string.course_stop_description, stop.name, time)
                            Row(
                                Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag(courseStopTag(index))
                                    .background(if (boarding) accent.copy(alpha = 0.12f) else Color.Transparent)
                                    .clearAndSetSemantics { contentDescription = description }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Marker(accent, filled = boarding)
                                Text(
                                    stop.name,
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (boarding) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (boarding) Text(stringResource(R.string.course_boarding), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                                Text(time, style = MaterialTheme.typography.bodyLarge, fontWeight = if (boarding) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                    Text(
                        stringResource(R.string.course_note),
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun Status(text: String) {
    Text(
        text,
        Modifier.padding(16.dp).testTag(COURSE_STATUS_TAG).semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Point de la ligne des arrêts : plein pour l'arrêt de montée, cerclé pour les autres (la forme porte le sens, pas la couleur seule). */
@Composable
private fun Marker(color: Color, filled: Boolean) {
    Box(Modifier.size(18.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
        if (!filled) Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface))
    }
}
