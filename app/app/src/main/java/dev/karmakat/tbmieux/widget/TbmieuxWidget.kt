package dev.karmakat.tbmieux.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import dev.karmakat.tbmieux.domain.WidgetState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Widget « prochain passage ». `SizeMode.Exact` (la taille réelle sert à remplir la hauteur et à compter les favoris visibles) : compact (2×1, un favori), moyen et grand (liste de favoris à deux
 * passages, avec défilement), voir [WidgetSizes].
 *
 * L'état affiché est lu dans le cache (jamais le réseau) : [provideGlance] ne fait que lire puis composer.
 */
class TbmieuxWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val models = try {
            loadModels(context, appWidgetId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Lecture du cache impossible : on affiche l'état « non configuré » plutôt que le cadre d'erreur de Glance.
            WidgetUiModelFactory(context.resources).createModels(appWidgetId, listOf(WidgetState.Empty), refreshing = false)
        }
        provideContent { WidgetContent(models) }
    }

    companion object {
        /** Lit le cache une seule fois pour les deux présentations (compacte et liste) ; la mise en page choisit selon la taille. */
        suspend fun loadModels(context: Context, appWidgetId: Int): WidgetModels {
            val deps = context.widgetDependencies()
            val states = WidgetStateLoader(deps).loadList(appWidgetId)
            requestRefreshIfStale(deps, states)
            val refreshing = isRefreshIndicatorShown(deps.widgetRefreshState.startedAt(), deps.clock.instant())
            val failed = lastForcedRefreshFailed(deps)
            return WidgetUiModelFactory(context.resources).createModels(appWidgetId, states, refreshing, failed)
        }

        /**
         * Quand le widget est dessiné avec des données de plus de 5 min (ou jamais chargées), demande une actualisation sans
         * `force` (plafond de 15 s par arrêt, travail unique `KEEP` : jamais de boucle). C'est ce qui rattrape un système (HyperOS)
         * qui a différé la tâche périodique ou tué le récepteur de déverrouillage : dès que le lanceur redessine le widget, les
         * données se remettent à jour.
         */
        suspend fun requestRefreshIfStale(deps: WidgetDependencies, states: List<WidgetState>) {
            if (states.none { it.needsRefresh() }) return
            try {
                deps.widgetScheduler.refreshSoon()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }

        private fun WidgetState.needsRefresh(): Boolean = when (this) {
            is WidgetState.Data -> mode != dev.karmakat.tbmieux.domain.WidgetTimeMode.Minutes
            is WidgetState.NoDeparture -> false
            is WidgetState.OutOfDate, is WidgetState.NotLoaded, is WidgetState.Unavailable -> true
            is WidgetState.Obsolete, WidgetState.Empty -> false
        }

        /** Redessine tous les widgets posés depuis le cache. */
        suspend fun updateAllWidgets(context: Context) = TbmieuxWidget().updateAll(context)
    }
}

/** Identifiants des widgets posés, d'après le système. */
fun systemLiveWidgetIds(context: Context): LiveWidgetIds = LiveWidgetIds {
    // Appel système (binder) : jamais sur le thread principal.
    withContext(Dispatchers.IO) { liveIds(context) }
}

private fun liveIds(context: Context): Set<Int> {
    val manager = AppWidgetManager.getInstance(context)
    return manager.getAppWidgetIds(android.content.ComponentName(context, TbmieuxWidgetReceiver::class.java)).toSet()
}
