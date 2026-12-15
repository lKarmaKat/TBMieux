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
 * Widget « prochain passage ». S5 : mise en page compacte uniquement (2×1) ; `SizeMode.Responsive` est déjà en place pour que
 * S6 y ajoute les formats moyen et grand sans toucher au cycle de vie.
 *
 * L'état affiché est lu dans le cache (jamais le réseau) : [provideGlance] ne fait que lire puis composer.
 */
class TbmieuxWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(WidgetSizes.ALL)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val model = try {
            loadModel(context, appWidgetId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Lecture du cache impossible : on affiche l'état « non configuré » plutôt que le cadre d'erreur de Glance.
            WidgetUiModelFactory(context.resources).create(appWidgetId, WidgetState.Empty, refreshing = false)
        }
        provideContent { CompactWidgetContent(model) }
    }

    companion object {
        suspend fun loadModel(context: Context, appWidgetId: Int): WidgetUiModel {
            val deps = context.widgetDependencies()
            val state = WidgetStateLoader(deps).loadCompact(appWidgetId)
            val refreshing = isRefreshIndicatorShown(deps.widgetRefreshState.startedAt(), deps.clock.instant())
            return WidgetUiModelFactory(context.resources).create(appWidgetId, state, refreshing)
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
