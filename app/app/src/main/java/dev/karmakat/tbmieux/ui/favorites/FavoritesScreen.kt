package dev.karmakat.tbmieux.ui.favorites

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.ui.common.LineBadge
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private val ParisZone: ZoneId = ZoneId.of("Europe/Paris")

@Composable
fun FavoritesRoute(viewModel: FavoritesViewModel, onAddFavorite: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val undoLabel = stringResource(R.string.favorites_undo)
    val restoreFailed = stringResource(R.string.favorites_restore_failed)
    val context = LocalContext.current

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is FavoritesEvent.Removed -> {
                    val message = context.getString(R.string.favorites_removed, event.favorite.lineCode, event.favorite.stopName)
                    snackbarHostState.currentSnackbarData?.dismiss()
                    val result = snackbarHostState.showSnackbar(
                        message = message,
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) viewModel.undoRemove(event.favorite)
                }
                FavoritesEvent.RestoreFailed -> {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(restoreFailed)
                }
            }
        }
    }

    FavoritesScreen(
        state = state,
        snackbarHostState = snackbarHostState,
        onAddFavorite = onAddFavorite,
        onRemove = viewModel::remove,
        onReorder = viewModel::reorder,
        onMove = viewModel::move,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    state: FavoritesUiState,
    snackbarHostState: SnackbarHostState,
    onAddFavorite: () -> Unit,
    onRemove: (Long) -> Unit,
    onReorder: (List<Long>) -> Unit,
    onMove: (Long, Int) -> Unit,
) {
    val screenState = state.toScreenState()
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.favorites_title)) }) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            if (screenState is FavoritesScreenState.Content) {
                ExtendedFloatingActionButton(
                    onClick = onAddFavorite,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.favorites_add)) },
                )
            }
        },
        bottomBar = { ReferentielFooter(state.referentiel) },
    ) { innerPadding ->
        when (screenState) {
            FavoritesScreenState.Loading -> Box(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                val loading = stringResource(R.string.favorites_loading)
                CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = loading })
            }
            FavoritesScreenState.Empty -> EmptyFavorites(onAddFavorite, Modifier.padding(innerPadding))
            is FavoritesScreenState.Content -> FavoritesList(
                favorites = screenState.favorites,
                contentPadding = innerPadding,
                onRemove = onRemove,
                onReorder = onReorder,
                onMove = onMove,
            )
        }
    }
}

@Composable
private fun EmptyFavorites(onAddFavorite: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.favorites_empty_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.favorites_empty_message),
            modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onAddFavorite) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
            Text(stringResource(R.string.favorites_add))
        }
    }
}

@Composable
private fun FavoritesList(
    favorites: List<Favorite>,
    contentPadding: PaddingValues,
    onRemove: (Long) -> Unit,
    onReorder: (List<Long>) -> Unit,
    onMove: (Long, Int) -> Unit,
) {
    // Ordre local pendant un glisser-déposer ; l'ordre définitif n'est écrit en base qu'au relâchement.
    var items by remember(favorites) { mutableStateOf(favorites) }
    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        items = items.toMutableList().apply { add(to.index, removeAt(from.index)) }
    }
    val currentItems by rememberUpdatedState(items)
    val direction = LocalLayoutDirection.current
    LazyColumn(
        state = lazyListState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = contentPadding.calculateStartPadding(direction),
            end = contentPadding.calculateEndPadding(direction),
            top = contentPadding.calculateTopPadding() + 8.dp,
            // Espace sous la dernière ligne pour ne pas la masquer derrière le bouton flottant.
            bottom = contentPadding.calculateBottomPadding() + 88.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(items, key = { it.id }) { favorite ->
            ReorderableItem(reorderableState, key = favorite.id) { isDragging ->
                FavoriteRow(
                    favorite = favorite,
                    isFirst = favorite.id == items.first().id,
                    isLast = favorite.id == items.last().id,
                    isDragging = isDragging,
                    onRemove = { onRemove(favorite.id) },
                    onMove = { delta -> onMove(favorite.id, delta) },
                    handleModifier = Modifier.draggableHandle(
                        onDragStopped = { onReorder(currentItems.map { it.id }) },
                    ),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FavoriteRow(
    favorite: Favorite,
    isFirst: Boolean,
    isLast: Boolean,
    isDragging: Boolean,
    onRemove: () -> Unit,
    onMove: (Int) -> Unit,
    handleModifier: Modifier,
) {
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.Settled) {
                false
            } else {
                onRemove()
                true
            }
        },
    )
    val description = stringResource(
        R.string.favorites_item_description,
        favorite.lineCode,
        favorite.stopName,
        favorite.directionLabel,
    )
    val moveUp = stringResource(R.string.favorites_move_up)
    val moveDown = stringResource(R.string.favorites_move_down)
    val delete = stringResource(R.string.favorites_delete)

    SwipeToDismissBox(
        state = dismissState,
        modifier = Modifier.padding(horizontal = 12.dp),
        backgroundContent = {
            Surface(
                modifier = Modifier.fillMaxSize(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                // L'icône apparaît du côté d'où part le balayage.
                val alignment = when (dismissState.dismissDirection) {
                    SwipeToDismissBoxValue.StartToEnd -> Alignment.CenterStart
                    else -> Alignment.CenterEnd
                }
                Box(contentAlignment = alignment, modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        },
    ) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            tonalElevation = if (isDragging) 8.dp else 1.dp,
            shadowElevation = if (isDragging) 8.dp else 0.dp,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .semantics(mergeDescendants = true) {
                            contentDescription = description
                            customActions = buildList {
                                if (!isFirst) add(CustomAccessibilityAction(moveUp) { onMove(-1); true })
                                if (!isLast) add(CustomAccessibilityAction(moveDown) { onMove(1); true })
                                add(CustomAccessibilityAction(delete) { onRemove(); true })
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LineBadge(code = favorite.lineCode)
                    Column(modifier = Modifier.padding(start = 12.dp)) {
                        Text(
                            text = favorite.stopName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = favorite.directionLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Box(
                    // Sans sémantique propre : TalkBack passe par les actions personnalisées de la ligne.
                    modifier = Modifier.size(48.dp).clearAndSetSemantics { }.then(handleModifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Menu,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReferentielFooter(info: ReferentielInfo) {
    val text = info.lastUpdated?.let {
        val formatted = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
            .withLocale(Locale.getDefault())
            .withZone(ParisZone)
            .format(it)
        stringResource(R.string.referentiel_footer, info.lineCount, info.stopPointCount, formatted)
    } ?: stringResource(R.string.referentiel_footer_never, info.lineCount, info.stopPointCount)
    Text(
        text = text,
        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}
