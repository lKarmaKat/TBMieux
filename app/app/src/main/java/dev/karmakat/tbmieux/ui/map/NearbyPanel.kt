package dev.karmakat.tbmieux.ui.map

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.SheetDetent
import kotlinx.coroutines.launch
import kotlin.math.abs

const val MAP_PANEL_TAG = "map_panel"
const val MAP_PANEL_HANDLE_TAG = "map_panel_handle"
const val MAP_PANEL_PILL_TAG = "map_panel_pill"
const val MAP_PANEL_TOGGLE_TAG = "map_panel_toggle"

/** Hauteur du volet au cran réduit (maquette : 88). Il ne disparaît jamais. */
val NEARBY_COLLAPSED_HEIGHT = 88.dp

/** Part de la hauteur de l'écran occupée à mi-hauteur (maquette : ≈ 45 %). */
const val NEARBY_HALF_FRACTION = 0.45f

/** Réserve en haut : barre d'état exclue, la barre de recherche (≈ 72 dp) reste visible au plein écran. */
val NEARBY_SEARCH_RESERVE = 72.dp

/** Réserve au-dessus du volet plein écran : bouton « Ma position » (48) + marge + mention OSM, pour qu'ils ne recouvrent pas la recherche. */
val NEARBY_FLOAT_RESERVE = 84.dp

/** Marge de caméra du haut : la zone visible commence sous la barre de recherche. */
val NEARBY_TOP_COVER = NEARBY_SEARCH_RESERVE

/** Facteur d'élan du geste (maquette : hauteur − vitesse × 6) : un geste rapide vise le cran suivant. */
private const val FLING_FACTOR = 6f

/**
 * Hauteurs (dp) des trois crans du volet (pures, testables) : [collapsed] fixe, [half] ≈ 45 % de [container], [full] = tout ce qui
 * reste sous la barre d'état, la recherche et la zone du bouton flottant. Toujours croissantes.
 */
data class PanelHeights(val collapsed: Float, val half: Float, val full: Float) {
    fun of(detent: SheetDetent): Float = when (detent) {
        SheetDetent.Collapsed -> collapsed
        SheetDetent.Half -> half
        SheetDetent.Full -> full
    }

    /** Hauteur tenable par le geste : entre le cran réduit et le plein écran. */
    fun clamp(height: Float): Float = height.coerceIn(collapsed, full)

    /**
     * Cran visé en lâchant le volet à [height], le dernier mouvement ayant été de [lastDelta] (dp, négatif = vers le haut) : le cran le
     * plus proche de la hauteur projetée (« accroche »).
     */
    fun snap(height: Float, lastDelta: Float): SheetDetent {
        val projected = height - lastDelta * FLING_FACTOR
        return SheetDetent.entries.minBy { abs(of(it) - projected) }
    }

    companion object {
        fun of(containerDp: Float, topInsetDp: Float): PanelHeights {
            val collapsed = NEARBY_COLLAPSED_HEIGHT.value
            val full = (containerDp - topInsetDp - NEARBY_SEARCH_RESERVE.value - NEARBY_FLOAT_RESERVE.value).coerceAtLeast(collapsed + 2f)
            val half = (containerDp * NEARBY_HALF_FRACTION).coerceIn(collapsed + 1f, full - 1f)
            return PanelHeights(collapsed, half, full)
        }
    }
}

/**
 * Glisser vertical sur l'en-tête du volet : [onDrag] reçoit chaque déplacement (px, négatif = vers le haut) ; [onEnd] reçoit le dernier
 * déplacement à la fin du geste (accroche au cran le plus proche) ; [onCancel] si le geste est interrompu. Les rappels sont lus à la
 * fin du geste : une recomposition ne le coupe pas (comme [detentDrag]).
 */
fun Modifier.panelDrag(onDrag: (Float) -> Unit, onEnd: (lastDeltaPx: Float) -> Unit, onCancel: () -> Unit = {}): Modifier = composed {
    val currentDrag by rememberUpdatedState(onDrag)
    val currentEnd by rememberUpdatedState(onEnd)
    val currentCancel by rememberUpdatedState(onCancel)
    pointerInput(Unit) {
        var last = 0f
        detectVerticalDragGestures(
            onDragStart = { last = 0f },
            onDragEnd = { currentEnd(last); last = 0f },
            onDragCancel = { currentCancel(); last = 0f },
            onVerticalDrag = { change, amount ->
                change.consume()
                if (amount != 0f) last = amount
                currentDrag(amount)
            },
        )
    }
}

/** Durée de l'animation du volet entre deux crans (ms). */
const val PANEL_ANIMATION_MS = 280

/**
 * Hauteur affichée du volet (dp) : animée vers le cran voulu, ou celle du doigt pendant le glisser ([dragHeight]). Au lâcher, le
 * volet repart de la hauteur atteinte (pas de saut) vers le cran le plus proche ([release] puis [settle]).
 */
@Stable
class PanelHeightState(initial: Float) {
    private val animated = Animatable(initial)

    var dragHeight by mutableStateOf<Float?>(null)
        private set

    val height: Float get() = dragHeight ?: animated.value

    /** Déplacement vertical du doigt ([deltaPx] négatif = vers le haut) : la hauteur suit, bornée aux crans extrêmes. */
    fun drag(deltaPx: Float, density: Float, heights: PanelHeights) {
        dragHeight = heights.clamp(height - deltaPx / density)
    }

    /** Fin du geste : cran visé, `null` si aucun glisser n'était en cours. La hauteur reste celle du doigt jusqu'à [settle]. */
    fun release(lastPx: Float, density: Float, heights: PanelHeights): SheetDetent? =
        dragHeight?.let { heights.snap(it, lastPx / density) }

    /** Repart de la hauteur du doigt vers [target]. */
    suspend fun settle(target: Float) {
        dragHeight?.let { animated.snapTo(it) }
        dragHeight = null
        animated.animateTo(target, tween(PANEL_ANIMATION_MS))
    }

    /** Changement de cran demandé ailleurs (bouton, pastille, Retour) : ignoré pendant un glisser, [settle] reprend la main. */
    suspend fun animateTo(target: Float) {
        if (dragHeight == null) animated.animateTo(target, tween(PANEL_ANIMATION_MS))
    }
}

/** Rappels du glisser branchés sur un [PanelHeightState] : à passer à [panelDrag]. */
class PanelController(val state: PanelHeightState, val onDrag: (Float) -> Unit, val onEnd: (Float) -> Unit, val onCancel: () -> Unit)

/**
 * Hauteur et glisser du volet : le cran [detent] vise `heights.of(detent)` ; un glisser suit le doigt puis accroche au cran le plus
 * proche et le rapporte par [onSetDetent].
 */
@Composable
fun rememberPanelController(heights: PanelHeights, detent: SheetDetent, onSetDetent: (SheetDetent) -> Unit): PanelController {
    val density by rememberUpdatedState(LocalDensity.current.density)
    val scope = rememberCoroutineScope()
    val target = heights.of(detent)
    val state = remember { PanelHeightState(target) }
    LaunchedEffect(target) { state.animateTo(target) }
    val currentHeights by rememberUpdatedState(heights)
    val currentDetent by rememberUpdatedState(detent)
    val currentSet by rememberUpdatedState(onSetDetent)
    return remember(state, scope) {
        PanelController(
            state = state,
            onDrag = { px -> state.drag(px, density, currentHeights) },
            onEnd = { last ->
                state.release(last, density, currentHeights)?.let { snapped ->
                    currentSet(snapped)
                    scope.launch { state.settle(currentHeights.of(snapped)) }
                }
            },
            onCancel = { if (state.dragHeight != null) scope.launch { state.settle(currentHeights.of(currentDetent)) } },
        )
    }
}

/** Ce que le volet des arrêts proches demande à l'écran. */
class NearbyActions(
    val onSetDetent: (SheetDetent) -> Unit = {},
    val onToggle: () -> Unit = {},
    /** Zone masquée de la carte (volet, recherche), rapportée à chaque changement de cran ou de taille d'écran. */
    val onCoverChanged: (dev.karmakat.tbmieux.domain.CameraPadding) -> Unit = {},
    val onUserMovedMap: () -> Unit = {},
)

/** Texte de la pastille du cran réduit selon le nombre d'arrêts proches (`null` : liste pas encore lue). */
@Composable
internal fun pillText(count: Int?): String = when {
    count == null -> stringResource(R.string.map_panel_pill_unknown)
    count == 0 -> stringResource(R.string.map_panel_pill_none)
    else -> pluralStringResource(R.plurals.map_panel_pill, count, count)
}

@Composable
private fun pillDescription(count: Int?): String = when {
    count == null -> stringResource(R.string.map_panel_pill_unknown_description)
    count == 0 -> stringResource(R.string.map_panel_pill_none_description)
    else -> pluralStringResource(R.plurals.map_panel_pill_description, count, count)
}

/**
 * Volet des arrêts proches (C6, specs/09 §20) : poignée glissable, titre ou pastille « 3 arrêts proches ▲ » au cran réduit, bouton ▲/▼.
 * [content] n'est composé qu'aux crans mi-hauteur et plein écran. Le volet ne se ferme jamais.
 */
@Composable
internal fun NearbyPanel(
    detent: SheetDetent,
    height: Dp,
    nearbyCount: Int?,
    title: String,
    actions: NearbyActions,
    onDragDelta: (Float) -> Unit,
    onDragEnd: (Float) -> Unit,
    onDragCancel: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth().height(height).testTag(MAP_PANEL_TAG),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        tonalElevation = 8.dp,
        shadowElevation = 8.dp,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().testTag(MAP_PANEL_HANDLE_TAG).panelDrag(onDragDelta, onDragEnd, onDragCancel)) {
                // Barre de poignée : décorative pour TalkBack (le bouton ▲/▼ et la pastille font le travail).
                Box(Modifier.fillMaxWidth().height(28.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                    Box(Modifier.width(44.dp).height(5.dp).background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(3.dp)))
                }
                Row(
                    Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (detent == SheetDetent.Collapsed) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            NearbyPill(nearbyCount) { actions.onSetDetent(SheetDetent.Half) }
                        }
                    } else {
                        Text(
                            title,
                            Modifier.weight(1f).semantics { heading() },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    PanelToggle(detent, actions.onToggle)
                }
            }
            if (detent != SheetDetent.Collapsed) {
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
            }
        }
    }
}

/** Pastille flottante du cran réduit : « 3 arrêts proches ▲ », toucher = mi-hauteur. Une seule cible TalkBack décrite en entier. */
@Composable
private fun NearbyPill(count: Int?, onOpen: () -> Unit) {
    val text = pillText(count)
    val description = pillDescription(count)
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        tonalElevation = 2.dp,
        shadowElevation = 3.dp,
    ) {
        Box(
            Modifier.defaultMinSize(minHeight = 48.dp)
                .testTag(MAP_PANEL_PILL_TAG)
                .clickable(role = Role.Button) { onOpen() }
                .clearAndSetSemantics {
                    contentDescription = description
                    role = Role.Button
                    onClick { onOpen(); true }
                }
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Bouton ▲/▼ (alternative au glisser, pour TalkBack) : annonce l'action et le cran courant. */
@Composable
private fun PanelToggle(detent: SheetDetent, onToggle: () -> Unit) {
    val expanding = detent != SheetDetent.Full
    val description = stringResource(if (expanding) R.string.map_panel_expand else R.string.map_panel_collapse)
    val state = stringResource(
        when (detent) {
            SheetDetent.Collapsed -> R.string.map_panel_state_collapsed
            SheetDetent.Half -> R.string.map_panel_state_half
            SheetDetent.Full -> R.string.map_panel_state_full
        },
    )
    IconButton(
        onClick = onToggle,
        Modifier.size(48.dp).testTag(MAP_PANEL_TOGGLE_TAG).clearAndSetSemantics {
            contentDescription = description
            stateDescription = state
            role = Role.Button
            onClick { onToggle(); true }
        },
    ) {
        Icon(if (expanding) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, contentDescription = null)
    }
}
