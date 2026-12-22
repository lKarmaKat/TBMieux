package dev.karmakat.tbmieux.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.Couple
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DayTimetable
import dev.karmakat.tbmieux.domain.DepartureDisplay
import dev.karmakat.tbmieux.domain.DeparturePresenter
import dev.karmakat.tbmieux.domain.LineMode
import dev.karmakat.tbmieux.domain.MapUiState
import dev.karmakat.tbmieux.domain.ParisZone
import dev.karmakat.tbmieux.domain.RouteColors
import dev.karmakat.tbmieux.domain.ScheduledPassage
import dev.karmakat.tbmieux.domain.SheetPassages
import dev.karmakat.tbmieux.domain.StopSheet
import dev.karmakat.tbmieux.domain.TimetableDates
import dev.karmakat.tbmieux.domain.Wheelchair
import dev.karmakat.tbmieux.domain.clock
import dev.karmakat.tbmieux.domain.formatClock
import dev.karmakat.tbmieux.domain.hourRealtime
import dev.karmakat.tbmieux.domain.lineModeOf
import dev.karmakat.tbmieux.ui.common.AlertCard
import dev.karmakat.tbmieux.ui.common.DepartureTextFormatter
import dev.karmakat.tbmieux.ui.common.LineBadge
import dev.karmakat.tbmieux.ui.common.LocalLineModes
import dev.karmakat.tbmieux.ui.common.rememberAlertTextFormatter
import dev.karmakat.tbmieux.ui.common.rememberDepartureTextFormatter
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

const val STOP_PAGE_SCROLL_TAG = "stop_page_scroll"
const val FULL_BACK_TAG = "full_back"
const val FULL_DIRECTION_TAG = "full_direction"
const val PASSAGES_RETRY_TAG = "passages_retry"
const val NEXT_PASSAGES_TAG = "next_passages"
const val TIMETABLE_UPDATED_TAG = "timetable_updated"
const val TIMETABLE_PREV_TAG = "timetable_prev"
const val TIMETABLE_NEXT_TAG = "timetable_next"
const val TIMETABLE_DATE_TAG = "timetable_date"
const val TIMETABLE_STATUS_TAG = "timetable_status"
const val TIMETABLE_RETRY_TAG = "timetable_retry"
const val TIMETABLE_PARTIAL_TAG = "timetable_partial_note"
const val TIMETABLE_SEPARATOR_TAG = "timetable_separator"
const val TRAFFIC_TAG = "traffic_card"
const val PRACTICAL_TAG = "practical_card"

fun fullCoupleTag(couple: Couple) = "full_couple_${couple.key.lineRef}_${couple.key.directionRef}"
fun timetableHourTag(hour: Int) = "timetable_hour_$hour"
fun timetableRowTag(tripId: Long) = "timetable_row_$tripId"
fun timetableDateChoiceTag(date: LocalDate) = "timetable_date_$date"

private val DayLong: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)
private val DayMedium: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMMM", Locale.FRENCH)
private val DayShort: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d", Locale.FRENCH)

private fun String.cap() = replaceFirstChar { it.uppercase(Locale.FRENCH) }

internal fun dayMedium(date: LocalDate) = date.format(DayMedium).cap()
internal fun dayShort(date: LocalDate) = date.format(DayShort).cap()
internal fun dayLong(date: LocalDate) = date.format(DayLong)

/** Actions de la page d'arrêt, regroupées pour que `MapScreen` ne les perde pas une à une. */
class StopPageActions(
    /** Ligne ou sens choisi : ouvre la page de la ligne. */
    val onSelectCouple: (CoupleKey) -> Unit,
    val onStar: (CoupleKey) -> Unit,
    /** Bouton retour rond : liste de l'arrêt, ou fermeture de la page. */
    val onBack: () -> Unit,
    val onAddToTrip: () -> Unit,
    val onPreviousDay: () -> Unit,
    val onNextDay: () -> Unit,
    val onSelectDate: (LocalDate) -> Unit,
    val onPickHour: (Int) -> Unit,
    val onOpenCourse: (ScheduledPassage) -> Unit,
    val onOpenPractical: () -> Unit,
    /** « Réessayer » des horaires : relance l'import. */
    val onRetryTimetables: () -> Unit,
    /** Mode « choisir sur la carte » : renvoie l'arrêt de la page. */
    val onChoose: () -> Unit,
    /** « Réessayer » après un échec des passages. */
    val onRetryPassages: () -> Unit = {},
)

/** Défilement de la page, gardé par `MapScreen` : le détail d'une course ne le perd pas ; une autre page repart en haut. */
class StopPagePosition {
    private val line = androidx.compose.foundation.ScrollState(0)
    private val list = androidx.compose.foundation.ScrollState(0)
    fun scrollOf(showsLine: Boolean) = if (showsLine) line else list

    /** Haut des cartes en pixels ; `NaN` : position d'ouverture. */
    var top by mutableFloatStateOf(Float.NaN)
    var framed: String? = null
}

/** Part de l'écran laissée à la carte à l'ouverture. */
private const val MAP_FRACTION = 0.4f

/** Passages affichés sur la page d'une ligne, et par sens dans la liste d'un arrêt à plusieurs lignes. */
private const val LINE_PASSAGES = 4
private const val LIST_PASSAGES = 2

/**
 * Page d'arrêt façon TBM (spec 13, C11) : la carte reste visible en haut ; les cartes blanches défilent d'un seul geste, d'abord
 * par-dessus la carte puis dans la page. Arrêt à une ligne : page de la ligne ; à plusieurs : liste des prochains passages.
 */
@Composable
fun StopPage(
    state: MapUiState,
    sheet: StopSheet,
    actions: StopPageActions,
    onCover: (dev.karmakat.tbmieux.domain.CameraPadding) -> Unit,
    position: StopPagePosition = remember { StopPagePosition() },
) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().testTag(MAP_SHEET_TAG)) {
        val statusTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
        val screen = maxHeight
        val maxTop = with(density) { (screen * MAP_FRACTION).toPx() }
        val minTop = with(density) { (statusTop + 64.dp).toPx() }
        LaunchedEffect(sheet.openedRef, sheet.stop.stopPointRef) {
            // Au retour du détail d'une course, la carte reste où l'utilisateur l'a laissée.
            if (position.framed == sheet.stop.stopPointRef) return@LaunchedEffect
            position.framed = sheet.stop.stopPointRef
            onCover(dev.karmakat.tbmieux.domain.CameraPadding(topDp = statusTop.value + 48f, bottomDp = screen.value * (1f - MAP_FRACTION)))
        }
        // La position repart en haut à chaque page (autre arrêt, liste ou ligne).
        androidx.compose.runtime.key(sheet.openedRef, sheet.showsLine) {
            val scroll = remember { position.scrollOf(sheet.showsLine) }
            val connection = remember(minTop, maxTop) {
                object : NestedScrollConnection {
                    // Vers le haut : les cartes montent d'abord sur la carte.
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                        if (available.y < 0) move(available.y) else Offset.Zero

                    // Vers le bas : une fois le contenu revenu en haut, la carte se découvre.
                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                        if (available.y > 0) move(available.y) else Offset.Zero

                    private fun move(dy: Float): Offset {
                        val current = position.top.takeUnless { it.isNaN() } ?: maxTop
                        val next = (current + dy).coerceIn(minTop, maxTop)
                        val used = next - current
                        position.top = next
                        return Offset(0f, used)
                    }
                }
            }
            Column(Modifier.fillMaxSize().padding(top = with(density) { (position.top.takeUnless { it.isNaN() } ?: maxTop).coerceIn(minTop, maxTop).toDp() })) {
                Attribution(Modifier.align(Alignment.End))
                Column(
                    Modifier.weight(1f).fillMaxWidth().testTag(STOP_PAGE_SCROLL_TAG).nestedScroll(connection).verticalScroll(scroll),
                ) {
                    if (sheet.showsLine || !sheet.couplesReady) LineHeader(state, sheet, actions) else StopHeader(state, sheet, actions)
                    Column(
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PassagesStatus(sheet, actions.onRetryPassages)
                        if (sheet.showsLine) {
                            NextPassagesCard(state, sheet)
                            if (!state.pickMode) TimetableCard(state, sheet, actions)
                        } else if (sheet.couplesReady) {
                            StopPassagesCard(state, sheet, actions)
                        }
                        if (sheet.routeUnavailable && sheet.showsLine) {
                            Text(stringResource(R.string.sheet_route_unavailable), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TrafficCard(state, sheet)
                        PracticalCard(actions.onOpenPractical)
                    }
                }
            }
        }
        RoundBack(sheet, actions.onBack, Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp))
        if (sheet.wheelchair == Wheelchair.Accessible) {
            // Décorative : le titre de la page dit déjà que l'arrêt est accessible.
            Surface(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp).clearAndSetSemantics { },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 4.dp,
            ) { Text(stringResource(R.string.sheet_accessible_chip), Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable
private fun RoundBack(sheet: StopSheet, onBack: () -> Unit, modifier: Modifier) {
    val description = stringResource(if (sheet.linePage && sheet.severalLines) R.string.page_back_stop else R.string.sheet_full_back)
    Surface(modifier.size(48.dp), shape = CircleShape, color = MaterialTheme.colorScheme.surface, shadowElevation = 4.dp) {
        IconButton(onClick = onBack, Modifier.testTag(FULL_BACK_TAG)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = description)
        }
    }
}

@Composable
private fun StopName(sheet: StopSheet) {
    val description = stringResource(
        if (sheet.wheelchair == Wheelchair.Accessible) R.string.sheet_title_accessible_description else R.string.sheet_title_description,
        sheet.stop.name,
    )
    Text(
        sheet.stop.name,
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description; heading() },
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
    )
}

/** Carte blanche d'une ligne : grande pastille à cheval sur son bord, nom, « → terminus » (changement de sens), favori et trajet. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun LineHeader(state: MapUiState, sheet: StopSheet, actions: StopPageActions) {
    val couple = sheet.selectedCouple
    var menuOpen by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Surface(Modifier.fillMaxWidth().padding(top = 40.dp, bottom = 4.dp), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 2.dp) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 48.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                StopName(sheet)
                if (couple != null) {
                    val sameLine = sheet.couples.filter { it.line.lineRef == couple.line.lineRef }
                    val spoken = couple.spokenLabel ?: couple.label
                    val menuDescription = stringResource(R.string.sheet_direction_menu_description, spoken)
                    val titleDescription = stringResource(R.string.sheet_full_title_description, couple.line.code, spoken, sheet.stop.name)
                    Box {
                        Row(
                            Modifier.defaultMinSize(minHeight = 48.dp).testTag(FULL_DIRECTION_TAG).then(
                                if (sameLine.size > 1) {
                                    Modifier.clickable(role = Role.Button) { menuOpen = true }
                                        .clearAndSetSemantics {
                                            contentDescription = menuDescription
                                            role = Role.Button
                                            onClick { menuOpen = true; true }
                                        }
                                } else {
                                    Modifier.clearAndSetSemantics { contentDescription = titleDescription }
                                },
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.timetable_row_terminus, couple.label),
                                Modifier.weight(1f, fill = false),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (sameLine.size > 1) Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            sameLine.forEach { c ->
                                DropdownMenuItem(
                                    text = { Text(c.label) },
                                    onClick = {
                                        menuOpen = false
                                        actions.onSelectCouple(c.key)
                                    },
                                    modifier = Modifier.testTag(fullCoupleTag(c)).semantics { selected = c.key == sheet.selected },
                                )
                            }
                        }
                    }
                }
                if (state.pickMode) ChooseButton(sheet.stop.name, actions.onChoose, Modifier.padding(vertical = 4.dp))
                if (couple != null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FavoriteButton(couple, sheet.stop.name, state.favoriteOf(couple.key) != null) { actions.onStar(couple.key) }
                        if (!state.pickMode) AddToTripChip(couple, actions.onAddToTrip)
                    }
                }
            }
        }
        if (couple != null) LineBadge(couple.line.code, Modifier.align(Alignment.TopCenter), official = state.colors[couple.key.lineRef], huge = true)
    }
}

@Composable
private fun FavoriteButton(couple: Couple, stopName: String, starred: Boolean, onStar: () -> Unit) {
    val description = stringResource(R.string.star_description, couple.line.code, couple.spokenLabel ?: couple.label, stopName)
    val action = stringResource(if (starred) R.string.star_remove_action else R.string.star_add_action)
    OutlinedButton(
        onClick = onStar,
        shape = CircleShape,
        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag(starTag(couple.key)).clearAndSetSemantics {
            contentDescription = description
            role = Role.Checkbox
            toggleableState = if (starred) ToggleableState.On else ToggleableState.Off
            onClick(label = action) { onStar(); true }
        },
    ) {
        Text((if (starred) "★ " else "☆ ") + action)
    }
}

@Composable
private fun AddToTripChip(couple: Couple, onAddToTrip: () -> Unit) {
    val description = stringResource(R.string.sheet_add_trip_description, couple.line.code, couple.spokenLabel ?: couple.label)
    FilledTonalButton(
        onClick = onAddToTrip,
        shape = CircleShape,
        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag(MAP_ADD_TRIP_TAG).semantics { contentDescription = description },
    ) { Text(stringResource(R.string.sheet_add_trip)) }
}

/** En-tête d'un arrêt à plusieurs lignes : poteau, nom, toutes les pastilles (trams d'abord). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun StopHeader(state: MapUiState, sheet: StopSheet, actions: StopPageActions) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 4.dp), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 2.dp) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(R.drawable.ic_stop_pole), contentDescription = null, Modifier.size(32.dp))
            StopName(sheet)
            val lines = sortedCouples(state, sheet).distinctBy { it.line.lineRef }
            val spoken = stringResource(R.string.page_lines_description, lines.joinToString(", ") { it.line.code })
            FlowRow(
                Modifier.clearAndSetSemantics { contentDescription = spoken },
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) { lines.forEach { LineBadge(it.line.code, official = state.colors[it.key.lineRef]) } }
            if (state.pickMode) ChooseButton(sheet.stop.name, actions.onChoose)
        }
    }
}

/** Couples dans l'ordre d'affichage : trams, puis les autres, par code (numérique d'abord) et sens. */
@Composable
private fun sortedCouples(state: MapUiState, sheet: StopSheet): List<Couple> {
    val modes = LocalLineModes.current
    return remember(sheet.couples, state.colors, modes) {
        sheet.couples.sortedWith(
            compareBy<Couple> {
                if ((modes[it.line.code] ?: lineModeOf(state.colors[it.key.lineRef]?.routeType, it.line.code)) == LineMode.Tram) 0 else 1
            }.thenBy { it.line.code.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.line.code }.thenBy { it.key.directionRef },
        )
    }
}

@Composable
private fun PassagesStatus(sheet: StopSheet, onRetry: () -> Unit) {
    // Liste d'un arrêt à plusieurs lignes : l'échec d'un autre quai se réessaie aussi.
    val failed = sheet.passages is SheetPassages.Failed || sheet.couples.any { sheet.passagesFor(it.key) is SheetPassages.Failed }
    val text = when {
        sheet.passages is SheetPassages.Loading -> R.string.sheet_passages_loading
        failed -> R.string.sheet_passages_failed
        else -> return
    }
    Text(
        stringResource(text),
        Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (failed) {
        val description = stringResource(R.string.page_retry_description)
        TextButton(
            onClick = onRetry,
            enabled = !sheet.refreshing,
            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag(PASSAGES_RETRY_TAG).semantics { contentDescription = description },
        ) { Text(stringResource(R.string.timetable_retry)) }
    }
}

@Composable
private fun NextPassagesHeader(live: Boolean) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.page_next_passages), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (live) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(painterResource(R.drawable.ic_approaching), contentDescription = null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.page_realtime), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** Temps à droite d'une ligne de passage : signal bleu si temps réel, marque « non suivi » si théorique. */
@Composable
private fun PassageTime(departure: DepartureDisplay, formatter: DepartureTextFormatter) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(formatter.short(departure), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Icon(
            painterResource(if (departure.realTime) R.drawable.ic_approaching else R.drawable.ic_no_tracking),
            contentDescription = null,
            Modifier.size(18.dp),
            tint = if (departure.realTime) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun passageSpoken(destination: String, departure: DepartureDisplay, formatter: DepartureTextFormatter): String = stringResource(
    if (departure.realTime) R.string.page_passage_realtime_description else R.string.page_passage_description,
    destination,
    formatter.spoken(departure),
)

/** « Prochains passages » d'une ligne, pour le sens choisi. */
@Composable
private fun NextPassagesCard(state: MapUiState, sheet: StopSheet) {
    val presenter = remember { DeparturePresenter() }
    val formatter = rememberDepartureTextFormatter()
    val couple = sheet.selectedCouple
    val passages = couple?.let { sheet.passagesOf(it.key, state.now, presenter, LINE_PASSAGES) }.orEmpty()
    SectionCard(Modifier.testTag(couple?.let { coupleTag(it.key) } ?: NEXT_PASSAGES_TAG)) {
        NextPassagesHeader(passages.any { it.realTime })
        BusStatus(state.buses, Modifier.padding(bottom = 4.dp))
        if (couple == null) {
            Text(stringResource(R.string.sheet_no_couples), style = MaterialTheme.typography.bodyMedium)
        } else if (passages.isEmpty() && sheet.passagesFor(couple.key) is SheetPassages.Loaded) {
            Text(stringResource(R.string.sheet_passages_none), style = MaterialTheme.typography.titleMedium)
        }
        passages.forEachIndexed { index, passage ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val destination = passage.destinationName ?: couple!!.label
            val description = passageSpoken(destination, passage, formatter)
            Row(
                Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clearAndSetSemantics { contentDescription = description },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(destination, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                PassageTime(passage, formatter)
            }
        }
    }
}

/** Arrêt à plusieurs lignes : une ligne par passage, groupées par ligne et sens ; toucher ouvre la page de la ligne. */
@Composable
private fun StopPassagesCard(state: MapUiState, sheet: StopSheet, actions: StopPageActions) {
    val presenter = remember { DeparturePresenter() }
    val formatter = rememberDepartureTextFormatter()
    val couples = sortedCouples(state, sheet)
    val byCouple = couples.map { it to sheet.passagesOf(it.key, state.now, presenter, LIST_PASSAGES) }
    SectionCard {
        NextPassagesHeader(byCouple.any { (_, list) -> list.any { it.realTime } })
        byCouple.forEachIndexed { index, (couple, passages) ->
            if (index > 0) HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
            val empty = when (sheet.passagesFor(couple.key)) {
                is SheetPassages.Loaded -> R.string.sheet_passages_none
                SheetPassages.Failed -> R.string.sheet_passages_failed
                SheetPassages.Loading -> R.string.sheet_passages_loading
            }
            for (i in 0 until maxOf(passages.size, 1)) {
                val passage = passages.getOrNull(i)
                val destination = passage?.destinationName ?: couple.label
                val detail = if (passage != null) passageSpoken(destination, passage, formatter) else destination + ", " + stringResource(empty)
                val description = stringResource(R.string.page_line_row_description, couple.line.code, detail)
                Row(
                    Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                        .then(if (i == 0) Modifier.testTag(coupleTag(couple.key)) else Modifier)
                        .clickable(role = Role.Button) { actions.onSelectCouple(couple.key) }
                        .clearAndSetSemantics {
                            contentDescription = description
                            role = Role.Button
                            onClick { actions.onSelectCouple(couple.key); true }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LineBadge(couple.line.code, official = state.colors[couple.key.lineRef])
                    Column(Modifier.weight(1f)) {
                        Text(destination, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (passage == null) Text(stringResource(empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (passage != null) PassageTime(passage, formatter)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** « Choisir cet arrêt » (mode « choisir sur la carte »), dans la carte d'en-tête. */
@Composable
fun ChooseButton(stopName: String, onChoose: () -> Unit, modifier: Modifier = Modifier) {
    // Le libellé accessible commence par le libellé visible (contrôle vocal : « Choisir cet arrêt »).
    val description = stringResource(R.string.sheet_choose_description, stopName)
    Button(
        onClick = onChoose,
        modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag(MAP_CHOOSE_TAG).semantics { contentDescription = description },
    ) { Text(stringResource(R.string.sheet_choose)) }
}

private fun ScheduledPassage.instantOn(date: LocalDate): java.time.Instant = date.atTime(clock).atZone(ParisZone).toInstant()

@Composable
private fun NextSeparator() {
    Row(Modifier.fillMaxWidth().testTag(TIMETABLE_SEPARATOR_TAG).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
            Text(stringResource(R.string.timetable_next_separator), Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
        }
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
    }
}

/** « 18h **39** ». */
private fun timeText(time: java.time.LocalTime, hourLabel: String) = buildAnnotatedString {
    append(hourLabel)
    append(' ')
    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("%02d".format(time.minute)) }
}

/** Un passage de l'heure : terminus à gauche ; heure à droite (prévue barrée si retard ou avance), passés grisés et barrés. */
@Composable
private fun TimetableRow(
    passage: ScheduledPassage,
    realtime: DepartureDisplay?,
    formatter: DepartureTextFormatter,
    passed: Boolean,
    onClick: () -> Unit,
) {
    val spokenTime = stringResource(R.string.spoken_at_time, passage.clock.formatClock())
    val base = if (realtime != null) {
        stringResource(R.string.timetable_row_realtime_description, passage.terminus, formatter.spoken(realtime))
    } else {
        stringResource(R.string.timetable_row_theoretical_description, passage.terminus, spokenTime)
    }
    val shown = realtime?.clockTime ?: passage.clock
    val changed = shown.hour != passage.clock.hour || shown.minute != passage.clock.minute
    val planned = if (changed) stringResource(R.string.timetable_row_planned_description, base, passage.clock.formatClock()) else base
    val description = if (passed) stringResource(R.string.timetable_row_passed_description, planned) else planned
    val color = if (passed) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
    val decoration = if (passed) TextDecoration.LineThrough else null
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag(timetableRowTag(passage.tripId))
            .clickable(role = Role.Button) { onClick() }
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick { onClick(); true }
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(passage.terminus, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = color, textDecoration = decoration, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (changed) {
            Text(
                timeText(passage.clock, stringResource(R.string.timetable_hour_label, passage.clock.hour)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textDecoration = TextDecoration.LineThrough,
            )
        }
        Text(timeText(shown, stringResource(R.string.timetable_hour_label, shown.hour)), style = MaterialTheme.typography.titleMedium, color = color, textDecoration = decoration)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// --- Info trafic et infos pratiques ----------------------------------------------------------------------------------

/** Encadré présent seulement quand il y a des messages (lignes de la page). */
@Composable
private fun TrafficCard(state: MapUiState, sheet: StopSheet) {
    val formatter = rememberAlertTextFormatter()
    val lines = if (sheet.showsLine) listOfNotNull(sheet.selected?.lineRef) else sheet.couples.map { it.key.lineRef }.distinct()
    val alerts: List<Alert> = lines.flatMap { state.trafficOf(it) }.distinctBy { it.id }
    if (alerts.isEmpty()) return
    SectionCard(Modifier.testTag(TRAFFIC_TAG)) {
        Text(stringResource(R.string.traffic_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            alerts.forEach { AlertCard(it, state.now, formatter) }
        }
    }
}

// --- Tous les horaires -------------------------------------------------------------------------------------------------

@Composable
private fun SectionCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) { Column(Modifier.padding(16.dp), content = { content() }) }
}

@Composable
private fun TimetableCard(state: MapUiState, sheet: StopSheet, actions: StopPageActions) {
    val presenter = remember { DeparturePresenter() }
    val formatter = rememberDepartureTextFormatter()
    val table = sheet.timetable
    val realtime = remember(sheet, state.now) { sheet.hourRealtime(state.now, presenter) }
    SectionCard {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.timetable_title),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(stringResource(R.string.timetable_subtitle), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            realtime.updatedSecondsAgo?.let { ago ->
                val text = if (ago < 60) stringResource(R.string.timetable_updated_seconds, ago.toInt()) else stringResource(R.string.timetable_updated_minutes, (ago / 60).toInt())
                Surface(Modifier.testTag(TIMETABLE_UPDATED_TAG), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (table == null) {
            TimetableMessage(stringResource(R.string.timetable_loading), live = true)
            return@SectionCard
        }
        DateRow(table.date, state.today, actions)
        // Ordre des cas : import en cours, chargement, aucun couple (rien à lire : ni « indisponible » ni « vide »), horaires absents,
        // échec de lecture, extrait partiel sans passage, vrai « aucun passage », sinon la liste.
        when {
            table.importing -> TimetableMessage(stringResource(R.string.timetable_importing), live = true)
            table.loading -> TimetableMessage(stringResource(R.string.timetable_loading), live = true)
            sheet.selectedCouple == null -> TimetableMessage(stringResource(R.string.timetable_no_couple))
            !table.available -> {
                TimetableMessage(stringResource(R.string.timetable_unavailable), live = true)
                RetryButton(actions.onRetryTimetables)
            }
            table.failed -> TimetableMessage(stringResource(R.string.timetable_failed))
            table.emptyPartial -> {
                TimetableMessage(stringResource(R.string.timetable_empty_partial), live = true)
                RetryButton(actions.onRetryTimetables)
            }
            table.empty -> TimetableMessage(stringResource(R.string.timetable_empty), live = true)
            else -> {
                if (table.partial) {
                    Text(
                        stringResource(R.string.timetable_partial_note),
                        Modifier.padding(top = 12.dp).testTag(TIMETABLE_PARTIAL_TAG),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    RetryButton(actions.onRetryTimetables)
                }
                HourPills(table, actions.onPickHour)
                val passed = table.hourPassages.map { passage ->
                    table.date == state.today && (realtime.byTrip[passage.tripId]?.at ?: passage.instantOn(table.date)).isBefore(state.now)
                }
                // Un seul repère, après le dernier passé, même si retards et avances alternent.
                val lastPassed = passed.lastIndexOf(true)
                table.hourPassages.forEachIndexed { index, passage ->
                    if (lastPassed >= 0 && index == lastPassed + 1) NextSeparator()
                    TimetableRow(passage, realtime.byTrip[passage.tripId], formatter, passed[index]) { actions.onOpenCourse(passage) }
                }
            }
        }
    }
}

@Composable
private fun RetryButton(onRetry: () -> Unit) {
    val description = stringResource(R.string.timetable_retry_description)
    TextButton(onClick = onRetry, Modifier.defaultMinSize(minHeight = 48.dp).testTag(TIMETABLE_RETRY_TAG).semantics { contentDescription = description }) {
        Text(stringResource(R.string.timetable_retry))
    }
}

@Composable
private fun TimetableMessage(text: String, live: Boolean = false) {
    Text(
        text,
        Modifier.padding(vertical = 16.dp).testTag(TIMETABLE_STATUS_TAG).then(if (live) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** ‹ jour ▾ › : jour précédent, choix dans les 30 jours à venir, jour suivant. */
@Composable
private fun DateRow(date: LocalDate, today: LocalDate, actions: StopPageActions) {
    var menuOpen by remember { mutableStateOf(false) }
    val canPrevious = TimetableDates.canGoPrevious(date, today)
    val canNext = TimetableDates.canGoNext(date, today)
    val previousText = stringResource(R.string.timetable_prev_day, dayLong(date.minusDays(1)))
    val nextText = stringResource(R.string.timetable_next_day, dayLong(date.plusDays(1)))
    val dateText = stringResource(R.string.timetable_date_description, dayLong(date))
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RoundArrow(canPrevious, previousText, TIMETABLE_PREV_TAG, actions.onPreviousDay) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null) }
        Box(Modifier.weight(1f)) {
            Surface(
                Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag(TIMETABLE_DATE_TAG)
                    .clickable(role = Role.Button) { menuOpen = true }
                    .clearAndSetSemantics {
                        contentDescription = dateText
                        role = Role.Button
                        onClick { menuOpen = true; true }
                    },
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Text(dayMedium(date), style = MaterialTheme.typography.titleMedium)
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                }
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                TimetableDates.choices(today).forEach { day ->
                    DropdownMenuItem(
                        text = { Text(dayMedium(day)) },
                        onClick = {
                            menuOpen = false
                            actions.onSelectDate(day)
                        },
                        modifier = Modifier.testTag(timetableDateChoiceTag(day)).semantics { selected = day == date },
                    )
                }
            }
        }
        RoundArrow(canNext, nextText, TIMETABLE_NEXT_TAG, actions.onNextDay) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) }
    }
}

@Composable
private fun RoundArrow(enabled: Boolean, description: String, tag: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Surface(
        Modifier.size(48.dp).testTag(tag)
            .clickable(enabled = enabled, role = Role.Button) { onClick() }
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                if (enabled) onClick { onClick(); true } else disabled()
            },
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (enabled) 1f else 0.4f),
    ) { Box(contentAlignment = Alignment.Center) { icon() } }
}

@Composable
private fun HourPills(table: DayTimetable, onPick: (Int) -> Unit) {
    val scroll = rememberScrollState()
    var selectedX by remember { mutableStateOf<Int?>(null) }
    // Une seule fois par liste affichée (ouverture, changement de jour ou de couple) : un défilement fait à la main est ensuite respecté.
    LaunchedEffect(table.date) { scroll.scrollTo(snapshotFlow { selectedX }.filterNotNull().first()) }
    // Un seul groupe de sélection (une pastille choisie à la fois) pour les services d'accessibilité.
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp).horizontalScroll(scroll).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        table.hours.forEach { hour ->
            val selected = hour == table.hour
            val count = table.passages.count { it.hour == hour }
            val spokenHour = pluralStringResource(R.plurals.timetable_hour_spoken, hour, hour)
            val description = pluralStringResource(R.plurals.timetable_hour_description, count, spokenHour, count)
            Surface(
                Modifier.defaultMinSize(minWidth = 60.dp, minHeight = 48.dp).testTag(timetableHourTag(hour))
                    .onGloballyPositioned { if (selected) selectedX = it.positionInParent().x.toInt() }
                    .clickable(role = Role.Tab) { onPick(hour) }
                    .clearAndSetSemantics {
                        contentDescription = description
                        role = Role.Tab
                        this.selected = selected
                        onClick { onPick(hour); true }
                    },
                shape = RoundedCornerShape(24.dp),
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.timetable_hour_label, hour), style = MaterialTheme.typography.titleMedium)
                    Text(dayShort(table.date), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun PracticalCard(onOpen: () -> Unit) {
    val description = stringResource(R.string.practical_description)
    SectionCard(
        Modifier.testTag(PRACTICAL_TAG)
            .clickable(role = Role.Button) { onOpen() }
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick { onOpen(); true }
            },
    ) {
        Text(stringResource(R.string.practical_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.practical_subtitle), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
