package dev.karmakat.tbmieux.ui.trips

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.END_OF_DAY
import dev.karmakat.tbmieux.domain.nextStopRefs
import dev.karmakat.tbmieux.domain.MAX_ITINERARIES
import dev.karmakat.tbmieux.domain.RangeError
import dev.karmakat.tbmieux.domain.Step
import dev.karmakat.tbmieux.domain.TripError
import dev.karmakat.tbmieux.domain.WALK_MARGIN_CHOICES
import dev.karmakat.tbmieux.domain.LineStop
import dev.karmakat.tbmieux.domain.lineSection
import dev.karmakat.tbmieux.domain.normalizeForSearch
import dev.karmakat.tbmieux.ui.common.LineBadge
import java.time.DayOfWeek
import java.time.LocalTime

/** Tous les effets de l'écran d'édition (le ViewModel en fournit une instance, les tests en fournissent d'autres). */
class TripEditActions(
    val onBack: () -> Unit = {},
    val onNameChange: (String) -> Unit = {},
    val addItinerary: () -> Unit = {},
    val removeItinerary: (Int) -> Unit = {},
    val removeStep: (Int, Int) -> Unit = { _, _ -> },
    val openStepForm: (Int) -> Unit = {},
    val cancelStepForm: () -> Unit = {},
    val retryLines: () -> Unit = {},
    val retryStops: () -> Unit = {},
    /** Ouverture de la grille de lignes : lit les lignes de l'arrêt de montée déjà choisi (filtre « Lignes de l'arrêt »). */
    val refreshServedLines: () -> Unit = {},
    val selectLine: (dev.karmakat.tbmieux.domain.LineSummary) -> Unit = {},
    val selectDirection: (dev.karmakat.tbmieux.domain.DirectionOption) -> Unit = {},
    val selectBoard: (LineStop) -> Unit = {},
    val selectAlight: (LineStop) -> Unit = {},
    val selectMargin: (Int) -> Unit = {},
    /** « Sur la carte » : ouvre la carte pour choisir l'arrêt de montée ou de descente (C4). */
    val pickOnMap: (StepStopRole, dev.karmakat.tbmieux.domain.PickConstraint) -> Unit = { _, _ -> },
    val confirmStep: () -> Unit = {},
    val toggleDay: (DayOfWeek) -> Unit = {},
    val setStart: (LocalTime) -> Unit = {},
    val setEnd: (LocalTime) -> Unit = {},
    val applyShortcut: (RangeShortcut) -> Unit = {},
    val save: () -> Unit = {},
    val delete: () -> Unit = {},
    val retryLoad: () -> Unit = {},
) {
    companion object {
        fun of(
            viewModel: TripEditViewModel,
            onBack: () -> Unit,
            pickOnMap: (StepStopRole, dev.karmakat.tbmieux.domain.PickConstraint) -> Unit = { _, _ -> },
        ) = TripEditActions(
            onBack = onBack,
            pickOnMap = pickOnMap,
            onNameChange = viewModel::onNameChange,
            addItinerary = viewModel::addItinerary,
            removeItinerary = viewModel::removeItinerary,
            removeStep = viewModel::removeStep,
            openStepForm = viewModel::openStepForm,
            cancelStepForm = viewModel::cancelStepForm,
            retryLines = viewModel::retryLines,
            retryStops = viewModel::retryStops,
            refreshServedLines = viewModel::refreshServedLines,
            selectLine = viewModel::selectLine,
            selectDirection = viewModel::selectDirection,
            selectBoard = viewModel::selectBoard,
            selectAlight = viewModel::selectAlight,
            selectMargin = viewModel::selectMargin,
            confirmStep = viewModel::confirmStep,
            toggleDay = viewModel::toggleDay,
            setStart = viewModel::setStart,
            setEnd = viewModel::setEnd,
            applyShortcut = viewModel::applyShortcut,
            save = viewModel::save,
            delete = viewModel::delete,
            retryLoad = viewModel::retryLoad,
        )
    }
}

@Composable
fun TripEditRoute(
    viewModel: TripEditViewModel,
    onClose: () -> Unit,
    onPickOnMap: (StepStopRole, dev.karmakat.tbmieux.domain.PickConstraint) -> Unit = { _, _ -> },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.events.collect { onClose() }
    }
    TripEditScreen(state, TripEditActions.of(viewModel, onClose, onPickOnMap))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripEditScreen(state: TripEditUiState, actions: TripEditActions) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(if (state.isNew) R.string.trip_edit_title_new else R.string.trip_edit_title_edit),
                        modifier = Modifier.semantics { heading() },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        when {
            state.loading -> Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                val loading = stringResource(R.string.trip_form_loading)
                CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = loading })
            }
            state.loadFailed -> Column(
                Modifier.fillMaxSize().padding(innerPadding).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    stringResource(R.string.trip_load_failed),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                OutlinedButton(onClick = actions.retryLoad, modifier = Modifier.padding(top = 16.dp).defaultMinSize(minHeight = 48.dp)) {
                    Text(stringResource(R.string.trip_form_retry))
                }
            }
            state.missing -> Box(Modifier.fillMaxSize().padding(innerPadding).padding(32.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.trip_missing))
            }
            else -> EditContent(state, actions, Modifier.padding(innerPadding))
        }
    }
}

@Composable
private fun EditContent(state: TripEditUiState, actions: TripEditActions, modifier: Modifier = Modifier) {
    var confirmDelete by remember { mutableStateOf(false) }
    Column(
        modifier = modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        NameCard(state, actions)
        ItinerariesCard(state, actions)
        RangeCard(state, actions)
        if (state.showErrors && state.errors.isNotEmpty()) ErrorsCard(state.errors)
        if (state.saveFailed) {
            Text(
                stringResource(R.string.trip_save_failed),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Button(
            onClick = actions.save,
            enabled = !state.saving,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
        ) {
            Text(stringResource(if (state.saving) R.string.trip_saving else R.string.trip_save))
        }
        if (!state.isNew) {
            OutlinedButton(onClick = { confirmDelete = true }, enabled = !state.saving, modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)) {
                Text(stringResource(R.string.trip_delete))
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.trip_delete_title)) },
            text = { Text(stringResource(R.string.trip_delete_message, state.name)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; actions.delete() }, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text(stringResource(R.string.trip_delete_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            content()
        }
    }
}

@Composable
private fun NameCard(state: TripEditUiState, actions: TripEditActions) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            OutlinedTextField(
                value = state.name,
                onValueChange = actions.onNameChange,
                modifier = Modifier.fillMaxWidth().testTag("trip_name"),
                label = { Text(stringResource(R.string.trip_name_label)) },
                placeholder = { Text(stringResource(R.string.trip_name_hint)) },
                singleLine = true,
            )
        }
    }
}

@Composable
private fun ItinerariesCard(state: TripEditUiState, actions: TripEditActions) {
    SectionCard(stringResource(R.string.trip_itineraries_title)) {
        state.itineraries.forEachIndexed { index, steps ->
            ItineraryCard(index, steps, state, actions)
        }
        if (state.itineraries.size < MAX_ITINERARIES) {
            OutlinedButton(onClick = actions.addItinerary, modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)) {
                Text(stringResource(R.string.trip_itinerary_add))
            }
        }
    }
}

@Composable
private fun ItineraryCard(index: Int, steps: List<Step>, state: TripEditUiState, actions: TripEditActions) {
    Card(
        modifier = Modifier.fillMaxWidth().testTag("itinerary_$index"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.trip_itinerary_title, index + 1),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                if (state.itineraries.size > 1) {
                    val description = stringResource(R.string.trip_itinerary_remove_description, index + 1)
                    IconButton(
                        onClick = { actions.removeItinerary(index) },
                        modifier = Modifier.size(48.dp).testTag("itinerary_remove_$index"),
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = description, tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (steps.isEmpty()) {
                Text(stringResource(R.string.trip_itinerary_no_step), style = MaterialTheme.typography.bodyMedium)
            }
            steps.forEachIndexed { stepIndex, step -> StepRow(index, stepIndex, step, actions) }
            val form = state.form
            if (form != null && form.itineraryIndex == index) {
                StepFormCard(form, isFirstStep = steps.isEmpty(), actions)
            } else {
                OutlinedButton(
                    onClick = { actions.openStepForm(index) },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                ) { Text(stringResource(R.string.trip_step_add)) }
            }
        }
    }
}

@Composable
private fun StepRow(itineraryIndex: Int, stepIndex: Int, step: Step, actions: TripEditActions) {
    val summary = if (step.hasAlight) {
        stringResource(R.string.trip_step_summary, step.directionLabel, step.alightStopName)
    } else {
        stringResource(R.string.trip_step_summary_no_alight, step.directionLabel)
    }
    val margin = if (stepIndex > 0) stringResource(R.string.trip_step_margin, step.walkMarginMinutes) else null
    var description = if (step.hasAlight) {
        stringResource(
            R.string.trip_step_description, stepIndex + 1, step.lineCode, step.boardStopName, step.directionLabel, step.alightStopName,
        )
    } else {
        stringResource(R.string.trip_step_description_no_alight, stepIndex + 1, step.lineCode, step.boardStopName, step.directionLabel)
    }
    if (stepIndex > 0) description = stringResource(R.string.trip_step_description_margin, description, step.walkMarginMinutes)
    val removeDescription = stringResource(R.string.trip_step_remove_description, stepIndex + 1, itineraryIndex + 1)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.weight(1f).clearAndSetSemantics { contentDescription = description },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LineBadge(step.lineCode)
            Column(Modifier.weight(1f)) {
                Text(step.boardStopName, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(summary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (margin != null) Text(margin, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        IconButton(onClick = { actions.removeStep(itineraryIndex, stepIndex) }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Default.Close, contentDescription = removeDescription, tint = MaterialTheme.colorScheme.error)
        }
    }
}

private data class PickerItem(val key: String, val label: String)

private enum class Picker { Line, Board, Direction, Alight, Margin }

@Composable
private fun StepFormCard(form: StepForm, isFirstStep: Boolean, actions: TripEditActions) {
    var picker by remember { mutableStateOf<Picker?>(null) }
    val choose = stringResource(R.string.trip_form_choose)
    val loading = stringResource(R.string.trip_form_loading)
    val needLine = stringResource(R.string.trip_form_choose_line_first)
    Card(modifier = Modifier.fillMaxWidth().testTag("step_form")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.trip_form_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            if (form.linesFailed) {
                Text(stringResource(R.string.trip_form_lines_failed), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = actions.retryLines, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text(stringResource(R.string.trip_form_retry)) }
            }
            LineField(
                form = form,
                placeholder = if (form.lines == null && !form.linesFailed) loading else choose,
                onClick = { picker = Picker.Line },
            )
            FormField(
                label = stringResource(R.string.trip_form_board),
                value = form.board?.name ?: if (form.line == null) needLine else if (form.stops == null && !form.stopsFailed) loading else choose,
                enabled = form.stops != null,
                onClick = { picker = Picker.Board },
            )
            StopChoiceButtons(
                which = StepStopRole.Board,
                mapEnabled = form.line != null && form.direction != null && form.stops != null,
                searchEnabled = form.stops != null,
                onMap = { mapConstraint(form, StepStopRole.Board)?.let { actions.pickOnMap(StepStopRole.Board, it) } },
                onSearch = { picker = Picker.Board },
            )
            FormField(
                label = stringResource(R.string.trip_form_direction),
                value = form.direction?.label ?: if (form.line == null) needLine else choose,
                enabled = form.directions.isNotEmpty(),
                onClick = { picker = Picker.Direction },
            )
            FormField(
                label = stringResource(R.string.trip_form_alight),
                value = form.alight?.name ?: if (form.line == null) needLine else if (form.stops == null && !form.stopsFailed) loading else choose,
                enabled = form.stops != null,
                onClick = { picker = Picker.Alight },
            )
            StopChoiceButtons(
                which = StepStopRole.Alight,
                mapEnabled = form.line != null && form.direction != null && form.stops != null,
                searchEnabled = form.stops != null,
                onMap = { mapConstraint(form, StepStopRole.Alight)?.let { actions.pickOnMap(StepStopRole.Alight, it) } },
                onSearch = { picker = Picker.Alight },
            )
            if (form.stopsFailed) {
                Text(stringResource(R.string.trip_form_stops_failed), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = actions.retryStops, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text(stringResource(R.string.trip_form_retry)) }
            }
            if (!isFirstStep) {
                FormField(
                    label = stringResource(R.string.trip_form_margin),
                    value = stringResource(R.string.trip_form_margin_value, form.margin),
                    enabled = true,
                    onClick = { picker = Picker.Margin },
                )
            }
            Text(stringResource(R.string.trip_form_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            form.error?.let {
                Text(
                    stringResource(if (it == StepFormError.SameStop) R.string.trip_form_same_stop else R.string.trip_form_incomplete),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = actions.confirmStep, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text(stringResource(R.string.trip_form_add)) }
                TextButton(onClick = actions.cancelStepForm, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text(stringResource(R.string.trip_form_cancel)) }
            }
        }
    }
    when (picker) {
        Picker.Line -> {
            LaunchedEffect(Unit) { actions.refreshServedLines() }
            LineGridSheet(
                lines = form.lines.orEmpty(),
                colors = form.routeColors,
                served = form.served,
                servedLoading = form.servedLoading,
                onPick = { line -> actions.selectLine(line); picker = null },
                onDismiss = { picker = null },
            )
        }
        Picker.Board, Picker.Alight -> {
            val isBoard = picker == Picker.Board
            PickerDialog(
                title = stringResource(if (isBoard) R.string.trip_picker_board else R.string.trip_picker_alight),
                items = pickerItems(if (isBoard) form.boardChoices else form.alightChoices, form.sequences),
                searchable = true,
                onPick = { key ->
                    form.stops?.firstOrNull { it.stopPointRef == key }?.let { if (isBoard) actions.selectBoard(it) else actions.selectAlight(it) }
                    picker = null
                },
                onDismiss = { picker = null },
            )
        }
        Picker.Direction -> PickerDialog(
            title = stringResource(R.string.trip_picker_direction),
            items = form.directions.map { PickerItem(it.directionRef, it.label) },
            searchable = false,
            onPick = { key -> form.directions.firstOrNull { it.directionRef == key }?.let(actions.selectDirection); picker = null },
            onDismiss = { picker = null },
        )
        Picker.Margin -> {
            val items = WALK_MARGIN_CHOICES.map { PickerItem(it.toString(), stringResource(R.string.trip_form_margin_value, it)) }
            PickerDialog(
                title = stringResource(R.string.trip_picker_margin),
                items = items,
                searchable = false,
                onPick = { key -> actions.selectMargin(key.toInt()); picker = null },
                onDismiss = { picker = null },
            )
        }
        null -> Unit
    }
}

/** Ce que la carte doit proposer pour [role] : le tracé du couple choisi et, pour la descente, seulement les arrêts après la montée. */
private fun mapConstraint(form: StepForm, role: StepStopRole): dev.karmakat.tbmieux.domain.PickConstraint? {
    val line = form.line ?: return null
    val direction = form.direction ?: return null
    return dev.karmakat.tbmieux.domain.PickConstraint(
        lineRef = line.lineRef,
        directionRef = direction.directionRef,
        lineCode = line.code,
        alight = role == StepStopRole.Alight,
        afterStopRef = if (role == StepStopRole.Alight) form.board?.stopPointRef else null,
    )
}

/** « Sur la carte » et « Rechercher » sous un champ d'arrêt (specs/09 §3.6) : deux manières de choisir le même arrêt. */
@Composable
private fun StopChoiceButtons(which: StepStopRole, mapEnabled: Boolean, searchEnabled: Boolean, onMap: () -> Unit, onSearch: () -> Unit) {
    val board = which == StepStopRole.Board
    val mapLabel = stringResource(R.string.trip_form_on_map)
    val searchLabel = stringResource(R.string.trip_form_search)
    val mapDescription = stringResource(if (board) R.string.trip_form_on_map_board_description else R.string.trip_form_on_map_alight_description)
    val searchDescription = stringResource(if (board) R.string.trip_form_search_board_description else R.string.trip_form_search_alight_description)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = onMap,
            enabled = mapEnabled,
            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag(if (board) STEP_BOARD_ON_MAP_TAG else STEP_ALIGHT_ON_MAP_TAG).clearAndSetSemantics {
                contentDescription = mapDescription
                role = Role.Button
                if (mapEnabled) onClick { onMap(); true } else disabled()
            },
        ) { Text(mapLabel, maxLines = 1) }
        OutlinedButton(
            onClick = onSearch,
            enabled = searchEnabled,
            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag(if (board) STEP_BOARD_SEARCH_TAG else STEP_ALIGHT_SEARCH_TAG).clearAndSetSemantics {
                contentDescription = searchDescription
                role = Role.Button
                if (searchEnabled) onClick { onSearch(); true } else disabled()
            },
        ) { Text(searchLabel, maxLines = 1) }
    }
}

const val STEP_BOARD_ON_MAP_TAG = "step_board_on_map"
const val STEP_ALIGHT_ON_MAP_TAG = "step_alight_on_map"
const val STEP_BOARD_SEARCH_TAG = "step_board_search"
const val STEP_ALIGHT_SEARCH_TAG = "step_alight_search"

/** Arrêts homonymes encore proposés (même sens) : départagés par « avant <arrêt suivant> », jamais par un numéro. */
@Composable
private fun pickerItems(stops: List<LineStop>, sequences: List<List<String>>?): List<PickerItem> {
    val resources = androidx.compose.ui.platform.LocalContext.current.resources
    return remember(stops, sequences) {
        val duplicated = stops.groupBy { normalizeForSearch(it.name) }.values.filter { it.size > 1 }.flatten().map { it.stopPointRef }.toSet()
        val next = if (duplicated.isEmpty() || sequences == null) emptyMap() else nextStopRefs(sequences, duplicated)
        val names = stops.associate { it.stopPointRef to it.name }
        stops.map { stop ->
            val hint = next[stop.stopPointRef]?.let(names::get)
            PickerItem(stop.stopPointRef, if (hint != null) resources.getString(R.string.trip_picker_same_name, stop.name, hint) else stop.name)
        }
    }
}

@Composable
private fun FormField(
    label: String,
    value: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    /** Description lue par TalkBack à la place de « libellé, valeur » ; posée sur le champ cliquable lui-même (jamais sur un parent). */
    description: String? = null,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { if (description != null) contentDescription = description },
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Champ « Ligne » : « Choisir » tant que rien n'est choisi, ensuite la pastille, « Ligne 34 · Bus » et « Changer ». Toute la zone est
 * le bouton qui ouvre la grille (specs/10).
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun LineField(form: StepForm, placeholder: String, onClick: () -> Unit) {
    val line = form.line
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(
                enabled = form.lines != null,
                onClickLabel = if (line != null) stringResource(R.string.trip_form_line_change_action) else null,
                role = Role.Button,
                onClick = onClick,
            ),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(stringResource(R.string.trip_form_line), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (line == null) {
                Text(placeholder, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            } else {
                // TalkBack : « Ligne, Ligne 34 · Bus, Changer de ligne, bouton » ; la pastille est déjà muette et le mot « Changer »
                // (visuel) est remplacé par l'étiquette d'action du bouton, pour ne pas être lu deux fois.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LineBadge(line.code, name = line.name, official = form.routeColors[line.lineRef])
                    Text(
                        stringResource(R.string.trip_form_line_value, line.code, lineKindLabel(lineSection(line.code, line.name))),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(R.string.trip_form_line_change),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.semantics { invisibleToUser() },
                    )
                }
            }
        }
    }
}

@Composable
private fun PickerDialog(
    title: String,
    items: List<PickerItem>,
    searchable: Boolean,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var filter by remember { mutableStateOf("") }
    val visible = remember(items, filter) {
        val needle = normalizeForSearch(filter)
        if (needle.isEmpty()) items else items.filter { needle in normalizeForSearch(it.label) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (searchable) {
                    OutlinedTextField(
                        value = filter,
                        onValueChange = { filter = it },
                        modifier = Modifier.fillMaxWidth().testTag("picker_filter"),
                        label = { Text(stringResource(R.string.trip_picker_filter)) },
                        singleLine = true,
                    )
                }
                if (visible.isEmpty()) {
                    Text(stringResource(R.string.trip_picker_none), modifier = Modifier.padding(vertical = 12.dp))
                }
                LazyColumn(contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(visible, key = { it.key }) { item ->
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable(role = Role.Button) { onPick(item.key) }
                                .padding(vertical = 12.dp),
                        )
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text(stringResource(R.string.trip_picker_close)) }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RangeCard(state: TripEditUiState, actions: TripEditActions) {
    val texts = rememberTripTexts()
    var timeDialog by remember { mutableStateOf<Boolean?>(null) } // true = début, false = fin
    SectionCard(stringResource(R.string.trip_range_title)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { actions.applyShortcut(RangeShortcut.Morning) }, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(stringResource(R.string.trip_range_morning))
            }
            OutlinedButton(onClick = { actions.applyShortcut(RangeShortcut.Evening) }, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(stringResource(R.string.trip_range_evening))
            }
            OutlinedButton(onClick = { actions.applyShortcut(RangeShortcut.AllDay) }, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(stringResource(R.string.trip_range_all_day))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            DayOfWeek.entries.forEach { day ->
                DayToggle(texts.dayInitial(day), texts.dayName(day), day in state.days) { actions.toggleDay(day) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val startDescription = stringResource(R.string.trip_range_start_description, texts.time(state.start))
            val endDescription = stringResource(R.string.trip_range_end_description, texts.time(state.end))
            FormField(
                stringResource(R.string.trip_range_start), texts.time(state.start), true,
                modifier = Modifier.weight(1f).testTag("range_start"), description = startDescription,
            ) { timeDialog = true }
            FormField(
                stringResource(R.string.trip_range_end), texts.time(state.end), true,
                modifier = Modifier.weight(1f).testTag("range_end"), description = endDescription,
            ) { timeDialog = false }
        }
        Text(
            texts.rangeSummary(state.range),
            style = MaterialTheme.typography.bodyMedium,
            color = if (state.range.isValid) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("range_summary"),
        )
    }
    timeDialog?.let { isStart ->
        TimeDialog(
            title = stringResource(if (isStart) R.string.trip_time_dialog_start else R.string.trip_time_dialog_end),
            initial = if (isStart) state.start else state.end,
            onConfirm = { time ->
                // Le sélecteur ne sait pas afficher 24:00 (il montre 23:59) : une fin inchangée reste à 24:00.
                val keepEndOfDay = !isStart && state.end == END_OF_DAY && time == LocalTime.of(23, 59)
                if (isStart) actions.setStart(time) else actions.setEnd(if (keepEndOfDay) END_OF_DAY else time)
                timeDialog = null
            },
            onDismiss = { timeDialog = null },
        )
    }
}

@Composable
private fun DayToggle(initial: String, name: String, selected: Boolean, onToggle: () -> Unit) {
    val state = stringResource(if (selected) R.string.trip_range_day_on else R.string.trip_range_day_off)
    Box(
        modifier = Modifier
            .size(48.dp)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics {
                contentDescription = name
                stateDescription = state
            },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.size(40.dp).clearAndSetSemantics { },
            shape = CircleShape,
            color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
            contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            border = if (selected) null else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(initial, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(title: String, initial: LocalTime, onConfirm: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val picker = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimeInput(state = picker) },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(LocalTime.of(picker.hour, picker.minute)) },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) { Text(stringResource(R.string.trip_time_ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun ErrorsCard(errors: List<TripError>) {
    Card(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.testTag("trip_errors"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.trip_errors_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            errors.forEach { error ->
                val text = when (error) {
                    TripError.NameBlank -> stringResource(R.string.trip_error_name)
                    TripError.NoItinerary -> stringResource(R.string.trip_error_no_itinerary)
                    TripError.TooManyItineraries -> stringResource(R.string.trip_error_too_many)
                    is TripError.ItineraryEmpty -> stringResource(R.string.trip_error_itinerary_empty, error.itineraryIndex + 1)
                    is TripError.SameStop -> stringResource(R.string.trip_error_same_stop, error.itineraryIndex + 1, error.stepIndex + 1)
                    is TripError.BadMargin -> stringResource(R.string.trip_error_margin, error.itineraryIndex + 1, error.stepIndex + 1)
                    is TripError.BadRange -> stringResource(
                        if (error.error == RangeError.NoDay) R.string.trip_range_summary_no_day else R.string.trip_range_summary_bad_hours,
                    )
                }
                Text(stringResource(R.string.trip_error_bullet, text), color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}
