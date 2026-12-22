package dev.karmakat.tbmieux.ui.map

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.BusLayer
import dev.karmakat.tbmieux.domain.BusLine
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.bubble

const val BUS_STATUS_TAG = "bus_status"

/** Texte des bus, alternative à la carte pour TalkBack (specs/12 §4) ; rien tant qu'il n'y a pas de donnée. */
@Composable
fun BusStatus(buses: BusLayer?, modifier: Modifier = Modifier) {
    if (buses == null) return
    val count = buses.vehicles.size
    val text = when {
        count > 0 -> pluralStringResource(R.plurals.map_bus_count, count, count)
        buses.unavailable -> stringResource(R.string.map_bus_unavailable)
        else -> stringResource(R.string.map_bus_none)
    }
    Text(text, modifier.testTag(BUS_STATUS_TAG), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Bulle du bus touché, formatée : « <ligne> → <destination> · il y a N s ». */
@Composable
fun busBubbleOf(buses: BusLayer?, lines: Map<CoupleKey, BusLine>): MapBusBubble? {
    val bubble = buses?.bubble(lines) ?: return null
    return MapBusBubble(bubble.point, stringResource(R.string.map_bus_bubble, bubble.lineCode, bubble.destination, bubble.ageSeconds.toInt()))
}
