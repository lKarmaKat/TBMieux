package dev.karmakat.tbmieux.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import dev.karmakat.tbmieux.MainActivity
import kotlinx.coroutines.CancellationException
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
    /** Action de l'intent du bouton « Actualiser » (activité relais [WidgetRefreshActivity]). */
    const val ACTION_REFRESH = "dev.karmakat.tbmieux.action.REFRESH_WIDGETS"

    /**
     * Intent du bouton « Actualiser ». C'est une **activité relais** transparente, pas un callback Glance : le callback passe
     * par un broadcast que HyperOS peut laisser sans effet quand l'application n'est pas démarrée (aucun signe, aucun log) ;
     * un lancement d'activité par le toucher d'un widget est toujours autorisé.
     */
    fun refresh(context: Context): Intent =
        Intent(context, WidgetRefreshActivity::class.java)
            .setAction(ACTION_REFRESH)
            .setData(Uri.parse("tbmieux://widget/refresh"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)

    /**
     * Appui sur le bouton : le clic est consigné AVANT tout (diagnostic de Réglages), puis [requestRefresh] ; le sort
     * (lancé ou ignoré car une actualisation est déjà signalée en cours) est consigné ensuite.
     *
     * @return vrai si l'actualisation a été lancée, faux si l'appui a été ignoré (l'appelant en informe l'utilisateur).
     */
    suspend fun onRefreshTapped(deps: WidgetDependencies): Boolean {
        val state = deps.widgetRefreshState
        runCatching { state.recordClick(WidgetClickInfo(deps.clock.instant(), WidgetClickOutcome.RECEIVED)) }
        val started = requestRefresh(deps)
        runCatching {
            state.recordClick(WidgetClickInfo(deps.clock.instant(), if (started) WidgetClickOutcome.STARTED else WidgetClickOutcome.IGNORED_BUSY))
        }
        return started
    }

    /**
     * Bouton de rafraîchissement : exécuté directement (sans passer par WorkManager, que HyperOS peut différer de plusieurs
     * minutes), `force`, chaque source bornée à [WidgetRefresher.FORCED_BUDGET]. L'indicateur est posé AVANT et le widget
     * redessiné aussitôt ; [WidgetRefresher.refresh] l'efface et redessine à la fin quoi qu'il arrive (échec, délai, annulation).
     * Un appui pendant qu'une actualisation est signalée en cours est ignoré (jamais deux requêtes forcées empilées).
     *
     * @return faux si l'appui a été ignoré.
     */
    suspend fun requestRefresh(deps: WidgetDependencies): Boolean {
        val now = deps.clock.instant()
        if (isRefreshIndicatorShown(deps.widgetRefreshState.startedAt(), now)) return false
        deps.widgetRefreshState.markStarted(now)
        try {
            deps.widgetUpdater.updateAll()
        } catch (e: CancellationException) {
            withContext(NonCancellable) { runCatching { deps.widgetRefreshState.clear() } }
            throw e
        } catch (_: Exception) {
            // Le redessin de l'indicateur est un confort ; l'actualisation continue.
        }
        deps.widgetRefresher.refresh(force = true)
        return true
    }
}
