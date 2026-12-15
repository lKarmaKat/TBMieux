package dev.karmakat.tbmieux.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
        val preselected = intent?.getLongExtra(WidgetIntents.EXTRA_FAVORITE_ID, NO_FAVORITE)?.takeIf { it != NO_FAVORITE && it > 0 }
        viewModelFactory {
            initializer {
                WidgetConfigViewModel(
                    appWidgetId = appWidgetId,
                    favorites = deps.favoriteRepository,
                    widgetConfig = deps.widgetConfig,
                    preselectedFavoriteId = preselected,
                    afterSave = {
                        deps.widgetUpdater.updateAll()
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
            if (appWidgetId !in live) {
                finish()
                return@launch
            }
            showContent()
        }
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
        onSelect = viewModel::select,
        onConfirm = viewModel::confirm,
        onCancel = onCancel,
        onAddFavorite = onAddFavorite,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetConfigScreen(
    state: WidgetConfigUiState,
    onSelect: (Long) -> Unit,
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
                    else -> FavoriteChoices(state, onSelect)
                }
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
private fun FavoriteChoices(state: WidgetConfigUiState, onSelect: (Long) -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = stringResource(R.string.widget_config_hint),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(state.favorites, key = { it.id }) { favorite ->
                FavoriteChoiceRow(favorite, selected = favorite.id == state.selectedId, onSelect = { onSelect(favorite.id) })
            }
        }
    }
}

/** Une ligne = une seule cible TalkBack (bouton radio décrit en entier), sélectionnable sur toute sa largeur. */
@Composable
internal fun FavoriteChoiceRow(favorite: Favorite, selected: Boolean, onSelect: () -> Unit) {
    val description = stringResource(R.string.widget_config_item_description, favorite.lineCode, favorite.stopName, favorite.directionLabel)
    val selectedLabel = stringResource(R.string.widget_config_item_selected)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clearAndSetSemantics {
                contentDescription = if (selected) "$description, $selectedLabel" else description
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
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
}
