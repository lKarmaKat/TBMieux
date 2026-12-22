package dev.karmakat.tbmieux.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.Couple
import dev.karmakat.tbmieux.domain.DayTimetable
import dev.karmakat.tbmieux.domain.DeparturePresenter
import dev.karmakat.tbmieux.domain.MapUiState
import dev.karmakat.tbmieux.domain.RouteColors
import dev.karmakat.tbmieux.domain.ScheduledPassage
import dev.karmakat.tbmieux.domain.StopSheet
import dev.karmakat.tbmieux.domain.TimetableDates
import dev.karmakat.tbmieux.domain.formatClock
import dev.karmakat.tbmieux.domain.clock
import dev.karmakat.tbmieux.domain.hourRealtime
import dev.karmakat.tbmieux.ui.common.AlertCard
import dev.karmakat.tbmieux.ui.common.DepartureTextFormatter
import dev.karmakat.tbmieux.ui.common.DepartureTimeView
import dev.karmakat.tbmieux.ui.common.LineBadge
import dev.karmakat.tbmieux.ui.common.rememberAlertTextFormatter
import dev.karmakat.tbmieux.ui.common.rememberDepartureTextFormatter
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

const val MAP_FULL_TAG = "map_full_sheet"
const val FULL_BACK_TAG = "full_back"
const val FULL_DIRECTION_TAG = "full_direction"
const val FULL_MAP_BUTTON_TAG = "full_map_button"
const val TIMETABLE_UPDATED_TAG = "timetable_updated"
const val TIMETABLE_PREV_TAG = "timetable_prev"
const val TIMETABLE_NEXT_TAG = "timetable_next"
const val TIMETABLE_DATE_TAG = "timetable_date"
const val TIMETABLE_STATUS_TAG = "timetable_status"
const val TIMETABLE_RETRY_TAG = "timetable_retry"
const val TIMETABLE_PARTIAL_TAG = "timetable_partial_note"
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

/** Actions du plein écran, regroupées pour que `MapScreen` ne les perde pas une à une (voir `MapWiringTest`). */
class FullSheetActions(
    val onSelectCouple: (dev.karmakat.tbmieux.domain.CoupleKey) -> Unit,
    val onStar: (dev.karmakat.tbmieux.domain.CoupleKey) -> Unit,
    val onBackToMap: () -> Unit,
    val onPreviousDay: () -> Unit,
    val onNextDay: () -> Unit,
    val onSelectDate: (LocalDate) -> Unit,
    val onPickHour: (Int) -> Unit,
    val onOpenCourse: (ScheduledPassage) -> Unit,
    val onOpenPractical: () -> Unit,
    /** « Réessayer » de l'écran des horaires : relance l'import. */
    val onRetryTimetables: () -> Unit,
    /** Mode « choisir sur la carte » : renvoie l'arrêt de la fiche. */
    val onChoose: () -> Unit,
)

/**
 * Cran haut (specs/09 §3.3) : en-tête compact (retour, badge, nom tronqué, sens ▾, étoile) puis, en défilement, « Tous les horaires »,
 * « Info trafic » et « Infos pratiques » ; un bouton « Carte » redescend au cran moyen.
 */
@Composable
fun StopSheetFull(state: MapUiState, sheet: StopSheet, actions: FullSheetActions, modifier: Modifier = Modifier) {
    val couple = sheet.selectedCouple
    Surface(modifier.fillMaxSize().testTag(MAP_FULL_TAG), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                FullHeader(state, sheet, couple, actions)
                if (state.pickMode) ChooseButton(sheet.stop.name, actions.onChoose, Modifier.padding(horizontal = 12.dp))
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TimetableCard(state, sheet, actions)
                    TrafficCard(state, couple)
                    PracticalCard(actions.onOpenPractical)
                    // Place pour le bouton « Carte » flottant.
                    Box(Modifier.size(72.dp))
                }
            }
            val mapDescription = stringResource(R.string.sheet_map_button_description)
            Surface(
                Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp).testTag(FULL_MAP_BUTTON_TAG)
                    .clickable(role = Role.Button) { actions.onBackToMap() }
                    .clearAndSetSemantics {
                        contentDescription = mapDescription
                        role = Role.Button
                        onClick { actions.onBackToMap(); true }
                    },
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 6.dp,
                tonalElevation = 6.dp,
            ) {
                Text(
                    stringResource(R.string.sheet_map_button),
                    Modifier.defaultMinSize(minHeight = 48.dp).padding(horizontal = 24.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun FullHeader(state: MapUiState, sheet: StopSheet, couple: Couple?, actions: FullSheetActions) {
    var menuOpen by remember { mutableStateOf(false) }
    val titleDescription = couple?.let {
        stringResource(R.string.sheet_full_title_description, it.line.code, it.spokenLabel ?: it.label, sheet.stop.name)
    } ?: stringResource(R.string.sheet_title_description, sheet.stop.name)
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = actions.onBackToMap, Modifier.size(48.dp).testTag(FULL_BACK_TAG)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.sheet_full_back))
        }
        if (couple != null) LineBadge(couple.line.code, official = state.colors[couple.key.lineRef])
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                sheet.stop.name,
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (couple != null) {
                val directionDescription = stringResource(R.string.sheet_direction_menu_description, couple.spokenLabel ?: couple.label)
                val canChoose = sheet.couples.size > 1
                Row(
                    Modifier.defaultMinSize(minHeight = 36.dp).testTag(FULL_DIRECTION_TAG)
                        .then(
                            if (canChoose) {
                                Modifier.clickable(role = Role.Button) { menuOpen = true }
                                    .clearAndSetSemantics {
                                        contentDescription = directionDescription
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
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (canChoose) Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    sheet.couples.forEach { c ->
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LineBadge(c.line.code, official = state.colors[c.key.lineRef])
                                    Text(c.label)
                                }
                            },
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
        if (couple != null) StarButton(couple, sheet.stop.name, state.favoriteOf(couple.key) != null, { actions.onStar(couple.key) })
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
private fun TimetableCard(state: MapUiState, sheet: StopSheet, actions: FullSheetActions) {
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
                table.hourPassages.forEachIndexed { index, passage ->
                    PassageRow(passage, realtime.byTrip[passage.tripId], formatter, showDivider = index > 0) { actions.onOpenCourse(passage) }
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

/** « Choisir cet arrêt » (mode « choisir sur la carte »), identique aux trois crans. */
@Composable
fun ChooseButton(stopName: String, onChoose: () -> Unit, modifier: Modifier = Modifier) {
    // Le libellé accessible commence par le libellé visible (contrôle vocal : « Choisir cet arrêt »).
    val description = stringResource(R.string.sheet_choose_description, stopName)
    Button(
        onClick = onChoose,
        modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag(MAP_CHOOSE_TAG).semantics { contentDescription = description },
    ) { Text(stringResource(R.string.sheet_choose)) }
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
private fun DateRow(date: LocalDate, today: LocalDate, actions: FullSheetActions) {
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

/** Un passage de l'heure : terminus à gauche, heure et chevron à droite ; en gras avec minutes quand le temps réel est connu. */
@Composable
private fun PassageRow(
    passage: ScheduledPassage,
    realtime: dev.karmakat.tbmieux.domain.DepartureDisplay?,
    formatter: DepartureTextFormatter,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val clockText = passage.clock.formatClock()
    val spokenTime = stringResource(R.string.spoken_at_time, clockText)
    val description = if (realtime != null) {
        stringResource(R.string.timetable_row_realtime_description, passage.terminus, formatter.spoken(realtime))
    } else {
        stringResource(R.string.timetable_row_theoretical_description, passage.terminus, spokenTime)
    }
    if (showDivider) androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).testTag(timetableRowTag(passage.tripId))
            .clickable(role = Role.Button) { onClick() }
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick { onClick(); true }
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.timetable_row_terminus, passage.terminus), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (realtime != null) {
            DepartureTimeView(realtime, formatter, MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        } else {
            Text(clockText, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// --- Info trafic et infos pratiques ----------------------------------------------------------------------------------

@Composable
private fun TrafficCard(state: MapUiState, couple: Couple?) {
    val formatter = rememberAlertTextFormatter()
    val alerts: List<Alert> = couple?.let { state.trafficOf(it.key.lineRef) }.orEmpty()
    SectionCard(Modifier.testTag(TRAFFIC_TAG)) {
        Text(stringResource(R.string.traffic_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                alerts.isNotEmpty() -> alerts.forEach { AlertCard(it, state.now, formatter) }
                state.alertsFetchedAt == null -> Text(stringResource(R.string.traffic_not_loaded), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> Text(stringResource(R.string.traffic_none), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
