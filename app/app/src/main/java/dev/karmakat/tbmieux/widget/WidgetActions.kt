package dev.karmakat.tbmieux.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import dev.karmakat.tbmieux.MainActivity
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Intents émis par le widget (corps, configuration) et leur lecture côté application. */
object WidgetIntents {
    const val ACTION_OPEN_FAVORITE = "dev.karmakat.tbmieux.action.OPEN_FAVORITE"
    const val ACTION_ADD_FAVORITE = "dev.karmakat.tbmieux.action.ADD_FAVORITE"
    const val ACTION_OPEN_APP = "dev.karmakat.tbmieux.action.OPEN_APP"
    const val ACTION_OPEN_TRIP = "dev.karmakat.tbmieux.action.OPEN_TRIP"
    const val EXTRA_TRIP_ID = "dev.karmakat.tbmieux.extra.TRIP_ID"
    const val EXTRA_FAVORITE_ID = "dev.karmakat.tbmieux.extra.FAVORITE_ID"

    /**
     * Ouvre le détail (E3) d'un favori. L'URI de données rend l'intent **distinct par favori** : deux `PendingIntent` qui ne
     * diffèrent que par leurs extras seraient confondus et le second écraserait le premier (mauvais favori ouvert).
     */
    fun openFavorite(context: Context, favoriteId: Long): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_FAVORITE)
            .setData(Uri.parse("tbmieux://favorite/$favoriteId"))
            .putExtra(EXTRA_FAVORITE_ID, favoriteId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    /** Ouvre le détail d'un trajet (widget des trajets) ; l'URI de données rend l'intent distinct par trajet (voir [openFavorite]). */
    fun openTrip(context: Context, tripId: Long): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_TRIP)
            .setData(Uri.parse("tbmieux://trip/$tripId"))
            .putExtra(EXTRA_TRIP_ID, tripId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    /** Trajet demandé par [intent], `null` si l'intent n'en demande aucun ou si l'identifiant est invalide. */
    fun tripIdOf(intent: Intent?): Long? {
        if (intent?.action != ACTION_OPEN_TRIP) return null
        return intent.getLongExtra(EXTRA_TRIP_ID, NO_ID).takeIf { it != NO_ID && it > 0 }
    }

    /** Ouvre l'application sur E1 (zone « mise à jour » des formats moyen et grand). */
    fun openApp(context: Context): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_APP)
            .setData(Uri.parse("tbmieux://home"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    /** Favori demandé par [intent], ou `null` si l'intent n'en demande aucun (lancement normal, extra absent ou invalide). */
    fun favoriteIdOf(intent: Intent?): Long? {
        if (intent?.action != ACTION_OPEN_FAVORITE) return null
        return intent.getLongExtra(EXTRA_FAVORITE_ID, NO_ID).takeIf { it != NO_ID && it > 0 }
    }

    /**
     * Ouvre l'ajout d'un favori (E2) : proposé par l'écran de configuration quand l'utilisateur n'a aucun favori. Lancé
     * « pour résultat » dans la même pile que la configuration (donc sans `NEW_TASK`, qui rendrait le résultat immédiat) :
     * `MainActivity` se ferme à la fin de l'ajout et l'utilisateur retombe sur la configuration.
     */
    fun addFavorite(context: Context): Intent =
        Intent(context, MainActivity::class.java).setAction(ACTION_ADD_FAVORITE)

    /** Écran de configuration (ou de reconfiguration) d'un widget : même contrat que celui du lanceur. */
    fun configure(context: Context, appWidgetId: Int): Intent =
        Intent(context, WidgetConfigActivity::class.java)
            .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
            .setData(Uri.parse("tbmieux://widget/$appWidgetId"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private const val NO_ID = -1L
}

/** Actions déclenchées par le widget, séparées des classes Glance pour être testées sans composition. */
object WidgetActions {
    /**
     * Bouton de rafraîchissement : travail unique prioritaire (`force`), indicateur de chargement, redessin. Un appui pendant
     * qu'une actualisation est déjà signalée en cours est ignoré (plafond de fréquence : jamais deux requêtes forcées empilées).
     */
    suspend fun requestRefresh(deps: WidgetDependencies) {
        val now = deps.clock.instant()
        if (isRefreshIndicatorShown(deps.widgetRefreshState.startedAt(), now)) return
        // L'indicateur est posé AVANT le travail : un travail rapide qui se termine tout de suite l'efface (sinon il resterait 60 s).
        deps.widgetRefreshState.markStarted(now)
        try {
            deps.widgetScheduler.refreshNow()
        } catch (e: Exception) {
            // Même annulé, l'indicateur doit être effacé (sinon il tourne jusqu'à 60 s) : écriture non annulable, puis on relance.
            withContext(NonCancellable) {
                try {
                    deps.widgetRefreshState.clear()
                } catch (_: Exception) {
                    // Le délai de 60 s de l'indicateur rattrape un échec d'écriture.
                }
            }
            throw e
        }
        deps.widgetRefresher.redraw()
    }
}

/** Callback Glance du bouton « Actualiser » (instancié par Glance : constructeur sans argument). */
class RefreshWidgetCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetActions.requestRefresh(context.widgetDependencies())
    }
}
