package dev.karmakat.tbmieux.ui.map

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import dev.karmakat.tbmieux.domain.NearbyTab
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.testTag as semanticsTestTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.NearbyDefaults
import dev.karmakat.tbmieux.domain.SheetDetent
import kotlinx.coroutines.launch
import kotlin.math.abs

const val MAP_PANEL_TAG = "map_panel"
const val MAP_PANEL_HANDLE_TAG = "map_panel_handle"
const val MAP_PANEL_PILL_TAG = "map_panel_pill"
const val MAP_PANEL_TOGGLE_TAG = "map_panel_toggle"
const val MAP_PANEL_GRIP_TAG = "map_panel_grip"

/** Opacité de la barre de poignée (contraste suffisant sur le volet). */
private const val HANDLE_ALPHA = 0.55f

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
 * Hauteurs (dp) des trois crans du volet (pures, testables) : [collapsed] = 88 dp au moins (davantage si le contenu mesuré est plus
 * haut : grande police), [half] ≈ 45 % de [container], [full] = tout ce qui reste sous la barre d'état, la recherche, la zone du bouton
 * flottant et la barre de navigation. Toujours croissantes.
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
        /**
         * [containerDp] : hauteur de la zone du volet (écran entier) ; [navBottomDp] : barre de navigation, que le volet ne recouvre pas
         * (le bouton « Ma position » ne doit pas mordre sur la recherche) ; [collapsedContentDp] : hauteur mesurée de l'en-tête réduit.
         */
        fun of(containerDp: Float, topInsetDp: Float, navBottomDp: Float = 0f, collapsedContentDp: Float = 0f): PanelHeights {
            val collapsed = maxOf(NEARBY_COLLAPSED_HEIGHT.value, collapsedContentDp)
            val full = (containerDp - topInsetDp - navBottomDp - NEARBY_SEARCH_RESERVE.value - NEARBY_FLOAT_RESERVE.value).coerceAtLeast(collapsed + 2f)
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
    /** « Effacer ma position » (bouton du cran réduit ; la liste a le sien). */
    val onClearLocation: () -> Unit = {},
    /** Passage touché dans une carte d'arrêt (C7 T6, D9) : groupe, couple, course annoncée (`journeyRef`). */
    val onOpenPassage: (groupRef: String, key: dev.karmakat.tbmieux.domain.CoupleKey, journeyRef: String?) -> Unit = { _, _, _ -> },
    /** Choix de l'onglet « Proches » ou « Dans la zone » (C8, D11). */
    val onSelectTab: (NearbyTab) -> Unit = {},
)

/** Texte de la pastille du cran réduit selon le nombre d'arrêts proches (`null` : liste pas encore lue). */
@Composable
internal fun pillText(count: Int?): String = when {
    count == null -> stringResource(R.string.map_panel_pill_unknown)
    count == 0 -> stringResource(R.string.map_panel_pill_none)
    else -> pluralStringResource(R.plurals.map_panel_pill, count, count)
}

/** Description de la pastille ; avec « Ma position » ([located]) : « N arrêts à moins de X m » (annoncée par la zone vive). */
@Composable
private fun pillDescription(count: Int?, located: Boolean): String = when {
    count == null -> stringResource(R.string.map_panel_pill_unknown_description)
    count == 0 && located -> stringResource(R.string.map_panel_pill_user_none_description, NearbyDefaults.RADIUS_METERS)
    count == 0 -> stringResource(R.string.map_panel_pill_none_description)
    located -> pluralStringResource(R.plurals.map_panel_pill_user_description, count, count, NearbyDefaults.RADIUS_METERS)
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
    located: Boolean,
    tab: NearbyTab = NearbyTab.Nearby,
    actions: NearbyActions,
    onCollapsedContentMeasured: (Int) -> Unit,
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
        NearbyPanelBody(detent, nearbyCount, located, tab, actions, onCollapsedContentMeasured, onDragDelta, onDragEnd, onDragCancel, content)
    }
}

/** Contenu du volet (en-tête glissable, liste) sans sa surface : hébergé seul par les tests tactiles (la `Surface` Material les bloque sous Robolectric). */
@Composable
internal fun NearbyPanelBody(
    detent: SheetDetent,
    nearbyCount: Int?,
    located: Boolean,
    tab: NearbyTab = NearbyTab.Nearby,
    actions: NearbyActions,
    onCollapsedContentMeasured: (Int) -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: (Float) -> Unit,
    onDragCancel: () -> Unit,
    content: @Composable () -> Unit,
) {
    // Hauteur naturelle de l'en-tête : au cran réduit, elle donne la hauteur minimale du cran (police agrandie).
    var headerPx by remember { mutableIntStateOf(0) }
    LaunchedEffect(detent, headerPx) {
        if (detent == SheetDetent.Collapsed && headerPx > 0) onCollapsedContentMeasured(headerPx)
    }
    val stateText = stringResource(
        when (detent) {
            SheetDetent.Collapsed -> R.string.map_panel_state_collapsed
            SheetDetent.Half -> R.string.map_panel_state_half
            SheetDetent.Full -> R.string.map_panel_state_full
        },
    )
    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).onSizeChanged { headerPx = it.height }
                .testTag(MAP_PANEL_HANDLE_TAG).panelDrag(onDragDelta, onDragEnd, onDragCancel),
        ) {
            // Barre de poignée : décorative pour TalkBack (le bouton ▲/▼ fait le travail) ; un toucher sans glisser change de cran.
            val onToggle by rememberUpdatedState(actions.onToggle)
            Box(
                Modifier.fillMaxWidth().height(28.dp)
                    .pointerInput(Unit) { detectTapGestures(onTap = { onToggle() }) }
                    .clearAndSetSemantics { semanticsTestTag = MAP_PANEL_GRIP_TAG },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.width(44.dp).height(5.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = HANDLE_ALPHA), RoundedCornerShape(3.dp)))
            }
            Row(
                Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (detent == SheetDetent.Collapsed) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        NearbyPill(nearbyCount, located) { actions.onSetDetent(SheetDetent.Half) }
                    }
                    // Au cran réduit aussi : « Effacer ma position » reste atteignable une fois la position trouvée.
                    if (located) {
                        IconButton(onClick = actions.onClearLocation, Modifier.size(48.dp).testTag(MAP_CLEAR_LOCATION_TAG)) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.map_user_clear))
                        }
                    }
                } else {
                    // Deux onglets à la place du titre (D11). Zone vive : le changement de cran est annoncé (le focus reste sur le bouton ▲/▼).
                    NearbyTabs(
                        tab,
                        actions.onSelectTab,
                        Modifier.weight(1f).semantics {
                            heading() // repère de titre du volet (les onglets remplacent l'ancien titre)
                            liveRegion = LiveRegionMode.Polite
                            stateDescription = stateText
                        },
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

const val MAP_TABS_TAG = "map_tabs"
const val MAP_TAB_NEARBY_TAG = "map_tab_nearby"
const val MAP_TAB_ZONE_TAG = "map_tab_zone"

/** Contrôle segmenté « Proches » / « Dans la zone » (D11) : chaque onglet est un `Tab` sélectionnable, l'état sélectionné est annoncé. */
@Composable
private fun NearbyTabs(selected: NearbyTab, onSelect: (NearbyTab) -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.map_tabs_description)
    Row(
        modifier.testTag(MAP_TABS_TAG).defaultMinSize(minHeight = 48.dp).semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NearbyTabItem(R.string.map_tab_nearby, selected == NearbyTab.Nearby, MAP_TAB_NEARBY_TAG) { onSelect(NearbyTab.Nearby) }
        NearbyTabItem(R.string.map_tab_zone, selected == NearbyTab.Zone, MAP_TAB_ZONE_TAG) { onSelect(NearbyTab.Zone) }
    }
}

@Composable
private fun NearbyTabItem(label: Int, selected: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        Modifier.defaultMinSize(minHeight = 48.dp).testTag(tag)
            .clip(RoundedCornerShape(24.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(label),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Pastille du cran réduit : « 3 arrêts proches ▲ », toucher = mi-hauteur. Pour TalkBack c'est une information (une seule cible décrite
 * en entier, annoncée quand « Ma position » la change), pas une action : l'action est le bouton ▲/▼, un seul arrêt pour la même chose.
 */
@Composable
private fun NearbyPill(count: Int?, located: Boolean, onOpen: () -> Unit) {
    val text = pillText(count)
    val description = pillDescription(count, located)
    val currentOpen by rememberUpdatedState(onOpen)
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
                // Toucher seulement (pas d'action sémantique : le bouton ▲/▼ est l'unique cible TalkBack pour agrandir).
                .pointerInput(Unit) { detectTapGestures(onTap = { currentOpen() }) }
                .clearAndSetSemantics {
                    contentDescription = description
                    if (located) liveRegion = LiveRegionMode.Polite
                }
                .padding(horizontal = 18.dp, vertical = 4.dp),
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
