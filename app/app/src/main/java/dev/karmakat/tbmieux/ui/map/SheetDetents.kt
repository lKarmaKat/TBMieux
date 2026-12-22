package dev.karmakat.tbmieux.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.composed
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.Couple
import dev.karmakat.tbmieux.domain.RouteColors
import dev.karmakat.tbmieux.domain.SheetDetent
import dev.karmakat.tbmieux.ui.common.LineBadge

const val SHEET_HANDLE_TAG = "sheet_handle"
const val SHEET_BANNER_TAG = "sheet_banner"
const val SHEET_ALL_TIMETABLES_TAG = "sheet_all_timetables"

/** Zone tactile de la poignée : 48 dp au moins (la barre dessinée reste fine). */
internal val HANDLE_HEIGHT = 48.dp

/** Distance verticale (dp) au-delà de laquelle un geste est un « tirer » et pas un simple toucher. */
private const val DRAG_THRESHOLD_DP = 24

/**
 * Tirer vers le haut ([onUp]) ou vers le bas ([onDown]) : un geste vertical d'au moins [DRAG_THRESHOLD_DP] change de cran. Posé sur
 * la poignée et le bandeau, jamais sur le contenu défilant de la fiche (pas de conflit avec le défilement).
 */
fun Modifier.detentDrag(onUp: () -> Unit, onDown: () -> Unit): Modifier = composed {
    // Les rappels sont lus à la fin du geste : une recomposition (tick, nouveau lambda) ne doit pas relancer `pointerInput` et couper le geste.
    val currentUp by rememberUpdatedState(onUp)
    val currentDown by rememberUpdatedState(onDown)
    pointerInput(Unit) {
        var total = 0f
        val threshold = DRAG_THRESHOLD_DP.dp.toPx()
        detectVerticalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = {
                if (total <= -threshold) currentUp() else if (total >= threshold) currentDown()
                total = 0f
            },
            onDragCancel = { total = 0f },
            onVerticalDrag = { change, amount ->
                change.consume()
                total += amount
            },
        )
    }
}

/**
 * Poignée de la fiche : tirer (haut / bas) ou toucher change de cran (toucher : mi-hauteur <-> plein écran). Pour TalkBack, une seule
 * cible qui annonce le cran courant et propose les actions « Agrandir » / « Réduire ».
 */
@Composable
fun SheetHandle(detent: SheetDetent, onUp: () -> Unit, onDown: () -> Unit, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val state = stringResource(
        when (detent) {
            SheetDetent.Collapsed -> R.string.sheet_detent_collapsed
            SheetDetent.Half -> R.string.sheet_detent_half
            SheetDetent.Full -> R.string.sheet_detent_full
        },
    )
    val description = stringResource(R.string.sheet_handle_description, state)
    val up = stringResource(R.string.sheet_handle_up)
    val down = stringResource(R.string.sheet_handle_down)
    Box(
        modifier.fillMaxWidth().height(HANDLE_HEIGHT).testTag(SHEET_HANDLE_TAG)
            .detentDrag(onUp, onDown)
            .clickable(role = Role.Button) { onToggle() }
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick { onToggle(); true }
                customActions = listOf(
                    CustomAccessibilityAction(up) { onUp(); true },
                    CustomAccessibilityAction(down) { onDown(); true },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(40.dp).height(4.dp).background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(2.dp)))
    }
}

/** Cran bas : simple bandeau (badge, arrêt, étoile) pour mieux voir la carte ; toucher ou tirer vers le haut rouvre la fiche. */
@Composable
fun CollapsedBanner(
    stopName: String,
    couple: Couple?,
    official: RouteColors?,
    starred: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onStar: () -> Unit,
    onClose: () -> Unit,
    pickMode: Boolean = false,
    onChoose: () -> Unit = {},
    buses: dev.karmakat.tbmieux.domain.BusLayer? = null,
) {
    val description = if (couple != null) {
        stringResource(R.string.sheet_banner_description, stopName, couple.line.code)
    } else {
        stringResource(R.string.sheet_banner_no_line_description, stopName)
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).defaultMinSize(minHeight = 64.dp)
                    .detentDrag(onUp, onDown)
                    .clickable(role = Role.Button) { onUp() }
                    .testTag(SHEET_BANNER_TAG)
                    .clearAndSetSemantics {
                        contentDescription = description
                        role = Role.Button
                        onClick { onUp(); true }
                    }
                    .padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (couple != null) LineBadge(couple.line.code, official = official)
                Text(stopName, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // Mode « choisir sur la carte » : « Choisir cet arrêt » reste à portée au cran bas.
            if (pickMode) {
                val chooseDescription = stringResource(R.string.sheet_choose_description, stopName)
                TextButton(onClick = onChoose, Modifier.defaultMinSize(minHeight = 48.dp).testTag(MAP_CHOOSE_TAG).semantics { contentDescription = chooseDescription }) {
                    Text(stringResource(R.string.sheet_choose))
                }
            }
            if (couple != null) StarButton(couple, stopName, starred, onStar)
            IconButton(onClick = onClose, Modifier.size(48.dp).testTag(MAP_SHEET_CLOSE_TAG)) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.sheet_close))
            }
        }
        BusStatus(buses, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
    }
}

/** Étoile d'un couple : une case à cocher de 48 dp (libellé stable, état par `toggleableState`, action « Ajouter / Retirer »). */
@Composable
fun StarButton(couple: Couple, stopName: String, starred: Boolean, onStar: () -> Unit, modifier: Modifier = Modifier) {
    val spokenDirection = couple.spokenLabel ?: couple.label
    val starDescription = stringResource(R.string.star_description, couple.line.code, spokenDirection, stopName)
    val starAction = stringResource(if (starred) R.string.star_remove_action else R.string.star_add_action)
    IconButton(
        onClick = onStar,
        modifier.size(48.dp).testTag(starTag(couple.key)).clearAndSetSemantics {
            contentDescription = starDescription
            role = Role.Checkbox
            toggleableState = if (starred) ToggleableState.On else ToggleableState.Off
            onClick(label = starAction) { onStar(); true }
        },
    ) {
        Icon(
            if (starred) Icons.Filled.Star else Icons.Outlined.Star,
            contentDescription = null,
            tint = if (starred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
