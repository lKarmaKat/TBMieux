package dev.karmakat.tbmieux.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import dev.karmakat.tbmieux.domain.MAX_WIDGET_FAVORITES
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.ui.common.LineBadge
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Écran de configuration du widget (pose et reconfiguration par appui long). Contrat Android : le résultat est
 * `RESULT_CANCELED` tant que l'utilisateur n'a pas validé (Retour ou « Annuler » : aucun widget n'est posé) ;
 * `RESULT_OK` + `EXTRA_APPWIDGET_ID` après l'enregistrement.
 */
class WidgetConfigActivity : ComponentActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    /**
     * Ajout d'un favori depuis cet écran : on y revient à la fin (retour de `MainActivity`). Aucun traitement du résultat :
     * la liste des favoris est observée, le nouveau favori y apparaît seul.
     */
    private val addFavoriteLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    private val viewModel: WidgetConfigViewModel by viewModels {
        val deps = widgetDependencies()
        val fromIntent = intent?.getLongExtra(WidgetIntents.EXTRA_FAVORITE_ID, NO_FAVORITE)?.takeIf { it != NO_FAVORITE && it > 0 }
        viewModelFactory {
            initializer {
                WidgetConfigViewModel(
                    appWidgetId = appWidgetId,
                    favorites = deps.favoriteRepository,
                    widgetConfig = deps.widgetConfig,
                    // Pose depuis « Ajouter un widget » (E3) : le favori d'origine, une seule fois.
                    preselection = { fromIntent ?: deps.pendingWidgetPin.consume(deps.clock.instant()) },
                    afterSave = {
                        deps.widgetRefresher.redraw()
                        deps.widgetScheduler.ensurePeriodic()
                        deps.widgetScheduler.refreshSoon()
                    },
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        appWidgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // Par défaut : annulation (le lanceur retire le widget en cours de pose).
        setResult(RESULT_CANCELED, resultIntent())
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        // L'activité est exportée (le lanceur la démarre) : un appelant quelconque ne doit pas pouvoir configurer un widget qui
        // n'existe pas. L'écran n'est affiché qu'une fois l'identifiant reconnu parmi les widgets posés.
        lifecycleScope.launch {
            val live = try {
                widgetDependencies().liveWidgetIds.get()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptySet()
            }
            // Certains lanceurs (HyperOS) n'ont pas encore rattaché l'identifiant à notre récepteur quand ils démarrent cette activité :
            // « pas dans la liste » ne suffit donc pas pour refuser (le widget serait retiré sans un mot). On vérifie aussi que le
            // système connaît cet identifiant et qu'il appartient à l'un de nos fournisseurs.
            if (appWidgetId !in live && !isOurAppWidget(appWidgetId)) {
                Log.w("WidgetConfigActivity", "Identifiant de widget inconnu : configuration refusée")
                finish()
                return@launch
            }
            showContent()
        }
    }

    private suspend fun isOurAppWidget(id: Int): Boolean = try {
        // Appel système (binder) : jamais sur le thread principal.
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            AppWidgetManager.getInstance(applicationContext).getAppWidgetInfo(id)?.provider?.packageName == packageName
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private fun showContent() {
        setContent {
            TBMieuxTheme {
                WidgetConfigRoute(
                    viewModel = viewModel,
                    onCancel = { finish() },
                    onSaved = {
                        setResult(RESULT_OK, resultIntent())
                        finish()
                        // Après le résultat : l'hôte lie le widget seulement maintenant (voir redrawAfterConfiguration).
                        widgetDependencies().redrawAfterConfiguration()
                    },
                    onAddFavorite = {
                        addFavoriteLauncher.launch(WidgetIntents.addFavorite(this))
                    },
                )
            }
        }
    }

    private fun resultIntent() = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)

    private companion object {
        const val NO_FAVORITE = -1L
    }
}

@Composable
fun WidgetConfigRoute(
    viewModel: WidgetConfigViewModel,
    onCancel: () -> Unit,
    onSaved: () -> Unit,
    onAddFavorite: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                WidgetConfigEvent.Saved -> onSaved()
            }
        }
    }
    WidgetConfigScreen(
        state = state,
        onToggle = viewModel::toggle,
        onMove = viewModel::move,
        onConfirm = viewModel::confirm,
        onCancel = onCancel,
        onAddFavorite = onAddFavorite,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetConfigScreen(
    state: WidgetConfigUiState,
    onToggle: (Long) -> Unit,
    onMove: (Long, Int) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onAddFavorite: () -> Unit,
) {
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.widget_config_title)) }) }) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    state.loading -> LoadingIndicator()
                    state.noFavorites -> NoFavorites(onAddFavorite)
                    else -> FavoriteChoices(state, onToggle, onMove)
                }
            }
            if (state.limitReached) {
                // Annoncé par TalkBack dès son apparition : l'utilisateur vient de toucher une case qui n'a rien fait.
                Text(
                    text = pluralStringResource(R.plurals.widget_config_limit, MAX_WIDGET_FAVORITES, MAX_WIDGET_FAVORITES),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (state.error) {
                Text(
                    text = stringResource(R.string.widget_config_error),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
            ) {
                OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
                if (!state.noFavorites) {
                    Button(onClick = onConfirm, enabled = state.canConfirm) { Text(stringResource(R.string.widget_config_confirm)) }
                }
            }
        }
    }
}

@Composable
private fun LoadingIndicator() {
    val description = stringResource(R.string.widget_config_loading)
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(modifier = Modifier.semantics { contentDescription = description })
    }
}

@Composable
private fun NoFavorites(onAddFavorite: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.widget_config_no_favorites_title),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.widget_config_no_favorites_message),
            modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onAddFavorite) { Text(stringResource(R.string.widget_config_add_favorite)) }
    }
}

@Composable
private fun FavoriteChoices(state: WidgetConfigUiState, onToggle: (Long) -> Unit, onMove: (Long, Int) -> Unit) {
    val selected = state.selected
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item(key = "hint") {
            Text(
                text = stringResource(R.string.widget_config_hint, MAX_WIDGET_FAVORITES),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (selected.isNotEmpty()) {
            item(key = "title-selected") { SectionHeader(stringResource(R.string.widget_config_section_selected)) }
            itemsIndexed(selected, key = { _, favorite -> "s${favorite.id}" }) { index, favorite ->
                FavoriteChoiceRow(
                    favorite = favorite,
                    checked = true,
                    position = index + 1 to selected.size,
                    onToggle = { onToggle(favorite.id) },
                    onMoveUp = if (index > 0) ({ onMove(favorite.id, -1) }) else null,
                    onMoveDown = if (index < selected.size - 1) ({ onMove(favorite.id, 1) }) else null,
                )
            }
        }
        val others = state.others
        if (others.isNotEmpty()) {
            item(key = "title-others") { SectionHeader(stringResource(R.string.widget_config_section_others)) }
            items(others, key = { "o${it.id}" }) { favorite ->
                FavoriteChoiceRow(favorite, checked = false, position = null, onToggle = { onToggle(favorite.id) }, onMoveUp = null, onMoveDown = null)
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

/**
 * Une ligne = une case à cocher décrite en entier (une seule cible TalkBack, avec sa position si elle est cochée) et, pour
 * un favori coché, deux boutons « Monter » / « Descendre » (48 dp) en frères de la case, jamais dans sa zone.
 */
@Composable
internal fun FavoriteChoiceRow(
    favorite: Favorite,
    checked: Boolean,
    position: Pair<Int, Int>?,
    onToggle: () -> Unit,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
) {
    val identity = stringResource(R.string.widget_config_item_description, favorite.lineCode, favorite.stopName, favorite.directionLabel)
    val description = position?.let { pluralStringResource(R.plurals.widget_config_item_position, it.second, identity, it.first, it.second) } ?: identity
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .weight(1f)
                .toggleable(value = checked, onValueChange = { onToggle() }, role = Role.Checkbox)
                .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)
                // L'état coché est annoncé par `toggleable` : pas de suffixe, il serait lu en double.
                .clearAndSetSemantics { contentDescription = description },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = checked, onCheckedChange = null)
            LineBadge(favorite.lineCode, modifier = Modifier.padding(start = 12.dp))
            Column(modifier = Modifier.padding(start = 12.dp)) {
                Text(favorite.stopName, style = MaterialTheme.typography.bodyLarge)
                Text(
                    favorite.directionLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (checked) {
            MoveButton(Icons.Default.KeyboardArrowUp, stringResource(R.string.widget_config_move_up, identity), onMoveUp)
            MoveButton(Icons.Default.KeyboardArrowDown, stringResource(R.string.widget_config_move_down, identity), onMoveDown)
        }
    }
}

@Composable
private fun MoveButton(icon: ImageVector, description: String, onClick: (() -> Unit)?) {
    IconButton(onClick = { onClick?.invoke() }, enabled = onClick != null) {
        Icon(icon, contentDescription = description)
    }
}
