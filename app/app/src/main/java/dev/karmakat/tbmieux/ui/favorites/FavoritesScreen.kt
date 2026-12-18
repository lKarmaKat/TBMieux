package dev.karmakat.tbmieux.ui.favorites

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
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
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.AlertLevel
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.ParisZone
import dev.karmakat.tbmieux.domain.FavoriteDepartures
import dev.karmakat.tbmieux.ui.common.AlertTextFormatter
import dev.karmakat.tbmieux.ui.common.DepartureTextFormatter
import dev.karmakat.tbmieux.ui.common.alertIcon
import dev.karmakat.tbmieux.ui.common.rememberAlertTextFormatter
import dev.karmakat.tbmieux.ui.common.rememberDepartureTextFormatter
import dev.karmakat.tbmieux.ui.common.DepartureTimeView
import dev.karmakat.tbmieux.ui.common.LineBadge
import dev.karmakat.tbmieux.ui.common.UnavailableNotice
import dev.karmakat.tbmieux.widget.BatteryOptimizationHelper
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun FavoritesRoute(
    viewModel: FavoritesViewModel,
    onAddFavorite: () -> Unit,
    onOpenFavorite: (Long) -> Unit,
    onOpenAlerts: () -> Unit,
    batteryBanner: BatteryBannerViewModel? = null,
    onOpenSettings: () -> Unit = {},
    onOpenTrips: () -> Unit = {},
    onOpenMap: () -> Unit = {},
) {
    val versionLabel = if (SHOW_VERSION_ON_HOME) dev.karmakat.tbmieux.BuildConfig.VERSION_NAME else null
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val undoLabel = stringResource(R.string.favorites_undo)
    val restoreFailed = stringResource(R.string.favorites_restore_failed)
    val context = LocalContext.current
    val formatter = rememberDepartureTextFormatter()
    val alertFormatter = rememberAlertTextFormatter()

    // Ouverture de l'écran ou retour de l'appli au premier plan : actualisation limitée à une fois par 30 s.
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        viewModel.onScreenStarted()
        batteryBanner?.refreshStatus() // retour des réglages de batterie
    }
    // Sortie de l'écran ou de l'appli : l'actualisation automatique s'arrête (aucune requête en arrière-plan).
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onScreenStopped() }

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
        formatter = formatter,
        alertFormatter = alertFormatter,
        onAddFavorite = onAddFavorite,
        onOpen = onOpenFavorite,
        onOpenAlerts = onOpenAlerts,
        onOpenSettings = onOpenSettings,
        onOpenTrips = onOpenTrips,
        onOpenMap = onOpenMap,
        versionName = versionLabel,
        onRefresh = viewModel::refresh,
        onRemove = viewModel::remove,
        onReorder = viewModel::reorder,
        onMove = viewModel::move,
        banner = {
            if (batteryBanner != null) {
                val helper = remember(context) { BatteryOptimizationHelper(context) }
                BatteryBannerHost(batteryBanner, openSettings = { helper.openSettings() })
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    state: FavoritesUiState,
    snackbarHostState: SnackbarHostState,
    formatter: DepartureTextFormatter,
    alertFormatter: AlertTextFormatter,
    onAddFavorite: () -> Unit,
    onOpen: (Long) -> Unit,
    onOpenAlerts: () -> Unit,
    onRefresh: () -> Unit,
    onRemove: (Long) -> Unit,
    onReorder: (List<Long>) -> Unit,
    onMove: (Long, Int) -> Unit,
    /** Bandeau d'aide Xiaomi (S5), placé au-dessus de la liste ; vide si inutile. */
    banner: @Composable () -> Unit = {},
    /** Ouvre les réglages (E5) : action de la barre supérieure. */
    onOpenSettings: () -> Unit = {},
    /** Ouvre la liste des trajets (S9a). */
    onOpenTrips: () -> Unit = {},
    onOpenMap: () -> Unit = {},
    /** Version affichée en bas de l'accueil ; null = rien (voir SHOW_VERSION_ON_HOME). */
    versionName: String? = null,
) {
    val screenState = state.toScreenState()
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(stringResource(R.string.favorites_title)) },
                    actions = {
                        AlertsAction(state.perturbationCount, alertFormatter, onOpenAlerts)
                        IconButton(onClick = onOpenMap, Modifier.testTag("map_entry")) {
                            Icon(Icons.Default.Place, contentDescription = stringResource(R.string.map_open_description))
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings_open))
                        }
                    },
                )
                TripsEntry(onOpenTrips)
            }
        },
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
        bottomBar = {
            Column {
                versionName?.let { VersionLabel(it) }
                ReferentielFooter(state.referentiel)
            }
        },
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
            is FavoritesScreenState.Content -> Column(modifier = Modifier.fillMaxSize().padding(top = innerPadding.calculateTopPadding())) {
                banner()
                StatusHeader(state, formatter, alertFormatter, onRefresh)
                PullToRefreshBox(
                    isRefreshing = state.refreshing,
                    onRefresh = onRefresh,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) {
                    FavoritesList(
                        state = state,
                        favorites = screenState.favorites,
                        formatter = formatter,
                        contentPadding = PaddingValues(
                            start = innerPadding.calculateStartPadding(LocalLayoutDirection.current),
                            end = innerPadding.calculateEndPadding(LocalLayoutDirection.current),
                            bottom = innerPadding.calculateBottomPadding(),
                        ),
                        onOpen = onOpen,
                        onRemove = onRemove,
                        onReorder = onReorder,
                        onMove = onMove,
                    )
                }
            }
        }
    }
}

/** Ligne d'entrée vers « Mes trajets » (S9a), visible dans tous les états de E1. */
@Composable
private fun TripsEntry(onClick: () -> Unit) {
    val description = stringResource(R.string.trips_entry_description)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .testTag("trips_entry")
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick { onClick(); true }
            },
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.trips_entry),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
            )
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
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
    state: FavoritesUiState,
    favorites: List<Favorite>,
    formatter: DepartureTextFormatter,
    contentPadding: PaddingValues,
    onOpen: (Long) -> Unit,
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
                    departures = state.departuresOf(favorite),
                    alertLevel = state.alertLevelOf(favorite),
                    unavailable = state.isUnavailable(favorite),
                    // L'en-tête « Données indisponibles » (région vive) l'annonce déjà : pas de répétition ligne par ligne.
                    announceUnavailable = !(state.unavailable && state.problem != null),
                    formatter = formatter,
                    onOpen = { onOpen(favorite.id) },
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
internal fun FavoriteRow(
    favorite: Favorite,
    departures: FavoriteDepartures,
    alertLevel: AlertLevel,
    /** Aucune donnée et la dernière actualisation a échoué : « Données indisponibles » au lieu de « Passages non chargés ». */
    unavailable: Boolean = false,
    /** Faux quand l'en-tête « Données indisponibles » est affiché : il est annoncé une seule fois (en-tête OU lignes). */
    announceUnavailable: Boolean = true,
    formatter: DepartureTextFormatter,
    onOpen: () -> Unit,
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
    val description = formatter.favoriteDescription(favorite, departures, alertLevel, unavailable, announceUnavailable)
    val openLabel = stringResource(R.string.favorites_item_open)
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
                        // Appui tactile : ouvre E3 (régression S3 : seul l'appui TalkBack fonctionnait). Placé avant les
                        // sémantiques, qui gardent la description unique, le rôle bouton et les actions personnalisées.
                        .clickable(onClick = onOpen)
                        // Description complète unique : les textes enfants (« − », « ~ », « min ») ne sont jamais lus.
                        .clearAndSetSemantics {
                            contentDescription = description
                            role = Role.Button
                            onClick(label = openLabel) { onOpen(); true }
                            customActions = buildList {
                                if (!isFirst) add(CustomAccessibilityAction(moveUp) { onMove(-1); true })
                                if (!isLast) add(CustomAccessibilityAction(moveDown) { onMove(1); true })
                                add(CustomAccessibilityAction(delete) { onRemove(); true })
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LineBadge(code = favorite.lineCode)
                    Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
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
                        if (favorite.obsolete) ObsoleteLine() else DepartureLine(departures, formatter, unavailable)
                    }
                }
                // Favori obsolète : proposition explicite de suppression (annulable par le Snackbar), jamais de suppression silencieuse.
                if (favorite.obsolete) {
                    TextButton(onClick = onRemove, modifier = Modifier.testTag(OBSOLETE_DELETE_TAG)) {
                        Text(stringResource(R.string.favorite_obsolete_delete))
                    }
                }
                alertIcon(alertLevel)?.let { icon ->
                    Box(
                        // Sans sémantique propre : TalkBack lit « perturbation en cours » dans la description de la ligne,
                        // dont l'action ouvre le même écran (E3, section des messages).
                        modifier = Modifier.size(48.dp).clearAndSetSemantics { testTag = ALERT_INDICATOR_TAG }.clickable(onClick = onOpen),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            icon,
                            contentDescription = null,
                            tint = if (alertLevel == AlertLevel.Perturbation) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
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

/** Passages d'un favori (2 à 3), « Aucun passage prévu » si vide, grisés au-delà de 15 min sans actualisation. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DepartureLine(departures: FavoriteDepartures, formatter: DepartureTextFormatter, unavailable: Boolean = false) {
    val dimmed = departures.age?.dimmed == true
    Column(modifier = Modifier.padding(top = 4.dp).alpha(if (dimmed) DIMMED_ALPHA else 1f)) {
        if (departures.departures.isEmpty()) {
            Text(
                text = formatter.emptyText(departures, unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                departures.departures.forEach { departure ->
                    Row(verticalAlignment = Alignment.Bottom) {
                        DepartureTimeView(departure, formatter, MaterialTheme.typography.titleMedium)
                        departure.deviationMinutes?.let { deviation ->
                            Text(
                                text = formatter.deviation(deviation),
                                modifier = Modifier.padding(start = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (deviation > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                            )
                        }
                    }
                }
            }
        }
        if (departures.directionSuspect) DirectionSuspectLabel()
    }
}

/** « Arrêt ou ligne supprimé du réseau » : remplace les passages d'un favori obsolète (aucune requête réseau pour lui). */
@Composable
private fun ObsoleteLine() {
    Row(modifier = Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Default.Warning,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.error,
        )
        Text(
            text = stringResource(R.string.favorite_obsolete),
            modifier = Modifier.padding(start = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
internal fun DirectionSuspectLabel(modifier: Modifier = Modifier) {
    Row(modifier = modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Default.Warning,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.error,
        )
        Text(
            text = stringResource(R.string.direction_suspect),
            modifier = Modifier.padding(start = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

/** Grisage des données de plus de 15 min : 0,8 (0,7 et 0,6 donnaient moins de 4,5 de contraste sur les textes secondaires en thème clair). */
private const val DIMMED_ALPHA = 0.8f

/** Repère de test de l'indicateur d'alerte (sa sémantique est effacée pour TalkBack). */
internal const val ALERT_INDICATOR_TAG = "alert-indicator"

/** Repère de test du bouton « Supprimer » d'un favori obsolète. */
internal const val OBSOLETE_DELETE_TAG = "obsolete-delete"

/** Repère de test de l'état « Données indisponibles » de E1. */
internal const val UNAVAILABLE_TAG = "unavailable"

/** Action « Perturbations » : ouvre E4 ; pastille avec le nombre de perturbations actives sur les lignes des favoris. */
@Composable
internal fun AlertsAction(perturbationCount: Int, formatter: AlertTextFormatter, onClick: () -> Unit) {
    val description = formatter.actionDescription(perturbationCount)
    IconButton(onClick = onClick) {
        BadgedBox(
            badge = { if (perturbationCount > 0) Badge { Text(perturbationCount.toString()) } },
            modifier = Modifier.clearAndSetSemantics { contentDescription = description },
        ) {
            Icon(Icons.Default.Notifications, contentDescription = null)
        }
    }
}

/** « màj il y a 2 min » et, après un échec d'actualisation, bandeau non bloquant (dernières données conservées). */
@Composable
private fun StatusHeader(state: FavoritesUiState, formatter: DepartureTextFormatter, alertFormatter: AlertTextFormatter, onRetry: () -> Unit) {
    val age = state.oldestAge
    val problem = state.problem
    Column(modifier = Modifier.fillMaxWidth()) {
        if (problem != null && state.unavailable) {
            // Rien en cache et la récupération échoue : message clair avec « Réessayer » (pas de bandeau doublon).
            UnavailableNotice(problem.failure, onRetry = onRetry, retryEnabled = !state.refreshing, modifier = Modifier.testTag(UNAVAILABLE_TAG))
        } else if (problem != null) {
            val message = formatter.refreshProblem(problem, age)
            Surface(
                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ) {
                Text(
                    text = message,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        state.alertAge?.takeIf { it.dimmed }?.let { alertAge ->
            // Messages de plus de 15 min : l'indicateur (ou son absence) peut être périmé, on l'écrit, grisé.
            val spoken = alertFormatter.messagesUpdatedSpoken(alertAge)
            Text(
                text = alertFormatter.messagesUpdated(alertAge),
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(DIMMED_ALPHA)
                    .padding(horizontal = 16.dp, vertical = 2.dp)
                    .semantics { contentDescription = spoken },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
            )
        }
        if (age != null) {
            val spokenUpdate = formatter.updatedSpoken(age)
            Text(
                text = formatter.updated(age),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .semantics { contentDescription = spokenUpdate },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
            )
        }
    }
}

/**
 * Point de bascule unique : mettre à false (ou supprimer ce drapeau, VersionLabel et le paramètre
 * versionName) pour retirer la version de l'accueil.
 */
const val SHOW_VERSION_ON_HOME = true

@Composable
internal fun VersionLabel(versionName: String) {
    Text(
        text = stringResource(R.string.home_version_label, versionName),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("home_version"),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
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
