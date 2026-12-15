package dev.karmakat.tbmieux.ui.add

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.domain.ReferentielDownloadState
import dev.karmakat.tbmieux.domain.StopGroup
import dev.karmakat.tbmieux.domain.StopPointChoice
import dev.karmakat.tbmieux.ui.common.LineBadge

@Composable
fun AddFavoriteRoute(viewModel: AddFavoriteViewModel, onClose: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val alreadyPresent = stringResource(R.string.add_already_present)
    val failed = stringResource(R.string.add_failed)

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                AddFavoriteEvent.Added -> onClose()
                AddFavoriteEvent.AlreadyPresent -> snackbarHostState.showSnackbar(alreadyPresent)
                AddFavoriteEvent.Failed -> snackbarHostState.showSnackbar(failed)
            }
        }
    }
    val goBack = { if (!viewModel.back()) onClose() }
    BackHandler(enabled = state.canGoBack) { viewModel.back() }

    AddFavoriteScreen(
        state = state,
        snackbarHostState = snackbarHostState,
        onBack = goBack,
        onQueryChange = viewModel::onQueryChange,
        onSelectGroup = viewModel::selectGroup,
        onSelectStopPoint = viewModel::selectStopPoint,
        onSelectLine = viewModel::selectLine,
        onSelectDirection = viewModel::selectDirection,
        onConfirm = viewModel::confirm,
        onRetryDirections = viewModel::retryDirections,
        onAcknowledgeChange = viewModel::setUnconfirmedAcknowledged,
        onRetryDownload = viewModel::retryReferentielDownload,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFavoriteScreen(
    state: AddFavoriteUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSelectGroup: (StopGroup) -> Unit,
    onSelectStopPoint: (StopPointChoice) -> Unit,
    onSelectLine: (LineSummary) -> Unit,
    onSelectDirection: (String) -> Unit,
    onConfirm: () -> Unit,
    onRetryDirections: () -> Unit,
    onAcknowledgeChange: (Boolean) -> Unit,
    onRetryDownload: () -> Unit,
) {
    val title = when (state.step) {
        AddStep.Search -> R.string.add_title
        is AddStep.StopPoints -> R.string.add_stops_title
        is AddStep.Lines -> R.string.add_lines_title
        is AddStep.Directions -> R.string.add_directions_title
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        val modifier = Modifier.fillMaxSize().padding(innerPadding)
        when (val step = state.step) {
            AddStep.Search -> if (state.referentielEmpty == true) {
                ReferentielEmpty(state.download, onRetryDownload, modifier)
            } else {
                SearchStep(state, onQueryChange, onSelectGroup, modifier)
            }
            is AddStep.StopPoints -> StopPointsStep(step, onSelectStopPoint, modifier)
            is AddStep.Lines -> LinesStep(step, onSelectLine, modifier)
            is AddStep.Directions -> DirectionsStep(step, onSelectDirection, onConfirm, onRetryDirections, onAcknowledgeChange, modifier)
        }
    }
}

@Composable
private fun ReferentielEmpty(download: ReferentielDownloadState, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // Indicateur seulement si un téléchargement est réellement en cours (pas de chargement sans fin hors ligne).
        if (download == ReferentielDownloadState.Downloading) CircularProgressIndicator()
        Text(
            text = stringResource(R.string.add_referentiel_empty),
            modifier = Modifier.padding(top = 16.dp),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(
                when (download) {
                    ReferentielDownloadState.WaitingForNetwork -> R.string.add_referentiel_waiting
                    ReferentielDownloadState.Failed -> R.string.add_referentiel_failed
                    else -> R.string.add_referentiel_empty_detail
                },
            ),
            modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onRetry) { Text(stringResource(R.string.add_referentiel_retry)) }
    }
}

@Composable
private fun SearchStep(
    state: AddFavoriteUiState,
    onQueryChange: (String) -> Unit,
    onSelectGroup: (StopGroup) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // Focus automatique à l'ouverture de E2 : le clavier s'affiche et la liste reste au-dessus (imePadding).
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    Column(modifier = modifier.imePadding()) {
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth().padding(16.dp).focusRequester(focusRequester),
            label = { Text(stringResource(R.string.add_search_label)) },
            placeholder = { Text(stringResource(R.string.add_search_hint)) },
            singleLine = true,
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.add_search_clear))
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        )
        when (val search = state.search) {
            SearchState.Idle -> Unit
            SearchState.Loading -> Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.padding(0.dp))
                Text(stringResource(R.string.add_search_loading))
            }
            SearchState.Error -> Message(stringResource(R.string.add_search_error))
            is SearchState.NoResults -> Message(stringResource(R.string.add_search_no_results, search.query))
            is SearchState.Results -> LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                if (search.truncated) {
                    item(key = "truncated") {
                        Text(
                            text = stringResource(R.string.add_search_truncated, AddFavoriteViewModel.MAX_RESULTS),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(search.groups, key = { it.normalizedName }) { group ->
                    val codes = group.lines.joinToString(", ") { it.code }
                    val description = stringResource(R.string.add_result_description, group.name, codes)
                    ListItem(
                        headlineContent = { Text(group.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Text(stringResource(R.string.add_result_lines, codes), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        },
                        modifier = Modifier
                            .clickable { onSelectGroup(group) }
                            .semantics(mergeDescendants = true) {
                                contentDescription = description
                            },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    Text(text = text, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun StopPointsStep(step: AddStep.StopPoints, onSelect: (StopPointChoice) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Message(stringResource(R.string.add_stops_subtitle, step.name))
        LazyColumn {
            items(step.choices.size) { index ->
                val choice = step.choices[index]
                val codes = choice.lines.joinToString(", ") { it.code }
                ListItem(
                    headlineContent = { Text(stringResource(R.string.add_stop_point, index + 1)) },
                    supportingContent = { Text(stringResource(R.string.add_stop_point_lines, codes)) },
                    modifier = Modifier.clickable { onSelect(choice) },
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun LinesStep(step: AddStep.Lines, onSelect: (LineSummary) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Message(stringResource(R.string.add_lines_subtitle, step.stopPoint.name))
        LazyColumn {
            items(step.stopPoint.lines, key = { it.lineRef }) { line ->
                val description = stringResource(R.string.add_line_description, line.code)
                ListItem(
                    leadingContent = { LineBadge(line.code) },
                    headlineContent = { Text(description) },
                    modifier = Modifier.clickable { onSelect(line) },
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun DirectionsStep(
    step: AddStep.Directions,
    onSelectDirection: (String) -> Unit,
    onConfirm: () -> Unit,
    onRetryDirections: () -> Unit,
    onAcknowledgeChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LineBadge(step.line.code)
            Text(
                text = stringResource(R.string.add_summary, step.line.code, step.stopPoint.name),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        when (val directions = step.directions) {
            DirectionsState.Loading -> Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator()
                Text(stringResource(R.string.add_directions_loading))
            }
            is DirectionsState.Loaded -> {
                val confirmed = directions.proposal.confirmed
                Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Message(
                        stringResource(if (confirmed) R.string.add_directions_confirmed else R.string.add_directions_unconfirmed),
                    )
                    if (!confirmed) {
                        OutlinedButton(
                            onClick = onRetryDirections,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        ) { Text(stringResource(R.string.add_directions_retry)) }
                    }
                    directions.proposal.options.forEach { option ->
                        val selected = option.directionRef == step.selectedDirectionRef
                        val label = if (confirmed) option.label else stringResource(R.string.add_direction_unconfirmed_suffix, option.label)
                        ListItem(
                            leadingContent = { RadioButton(selected = selected, onClick = null) },
                            headlineContent = { Text(label) },
                            modifier = Modifier.selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { onSelectDirection(option.directionRef) },
                            ),
                        )
                        HorizontalDivider()
                    }
                    if (!confirmed) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(
                                    value = step.unconfirmedAcknowledged,
                                    role = Role.Checkbox,
                                    onValueChange = onAcknowledgeChange,
                                )
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Checkbox(checked = step.unconfirmedAcknowledged, onCheckedChange = null)
                            Text(stringResource(R.string.add_directions_acknowledge), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    Button(
                        onClick = onConfirm,
                        enabled = step.canConfirm,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.add_confirm)) }
                }
            }
        }
    }
}
