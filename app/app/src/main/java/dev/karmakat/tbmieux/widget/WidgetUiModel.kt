package dev.karmakat.tbmieux.widget

import android.content.res.Resources
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.AlertLevel
import dev.karmakat.tbmieux.domain.WidgetFavorite
import dev.karmakat.tbmieux.domain.WidgetState
import dev.karmakat.tbmieux.domain.WidgetTimeMode
import dev.karmakat.tbmieux.domain.formatClock
import dev.karmakat.tbmieux.ui.common.AlertTextFormatter
import dev.karmakat.tbmieux.ui.common.DepartureTextFormatter

/** Ce qu'un appui sur le corps du widget ouvre. */
sealed interface WidgetTarget {
    /** Détail (E3) du favori. */
    data class Favorite(val favoriteId: Long) : WidgetTarget

    /** Écran de configuration du widget (aucun favori). */
    data object Configure : WidgetTarget
}

/**
 * Tout ce que la mise en page du widget compact affiche, avec les textes déjà résolus : la composition Glance ne contient
 * aucune règle, ce qui la rend triviale à tester et laisse la logique dans des fonctions pures.
 */
data class WidgetUiModel(
    val appWidgetId: Int,
    /** `null` : état « aucun favori ». */
    val lineCode: String?,
    val stopName: String?,
    /** Texte principal : prochain passage (« 4 min », « 13:08 », « ~13:08 ») ou message (« Aucun passage prévu »). */
    val primaryText: String,
    /** « màj 12:04 » ; `null` quand l'heure de mise à jour n'a pas de sens (aucun favori, non chargé). */
    val updatedText: String?,
    /** Vrai en heures/grisé : la mention « màj » est obligatoire, même sur une petite taille. */
    val updatedRequired: Boolean,
    /** Grisé : donnée de plus de 15 min. */
    val dimmed: Boolean,
    /** Texte principal en gras (un vrai passage) ou message discret. */
    val isDeparture: Boolean,
    val alert: AlertLevel,
    /** Libellé de l'icône d'alerte (« Perturbation », « Information ») ; `null` sans alerte. */
    val alertLabel: String?,
    /** Description unique du corps du widget pour TalkBack. */
    val bodyDescription: String,
    val refreshDescription: String,
    val refreshing: Boolean,
    val target: WidgetTarget,
)

/** Fabrique de [WidgetUiModel] : pure vis-à-vis de l'état, les textes viennent de `strings.xml`. */
class WidgetUiModelFactory(private val resources: Resources) {
    private val formatter = DepartureTextFormatter(resources)
    private val alertFormatter = AlertTextFormatter(resources)

    fun create(appWidgetId: Int, state: WidgetState, refreshing: Boolean): WidgetUiModel {
        val refreshDescription = resources.getString(if (refreshing) R.string.widget_refreshing else R.string.widget_refresh)
        return when (state) {
            is WidgetState.Data -> {
                val first = state.nextDepartures.first()
                val updated = resources.getString(R.string.widget_updated, state.lastUpdate.formatClock())
                val spoken = buildList {
                    add(identity(state.favorite))
                    alertFormatter.levelSpoken(state.favorite.alert)?.let(::add)
                    // Le format compact n'affiche que le prochain passage : la description lit ce qui est affiché.
                    add(resources.getString(R.string.spoken_next, formatter.spoken(first, first = true)))
                    if (state.mode != WidgetTimeMode.Minutes) {
                        add(resources.getString(R.string.spoken_widget_updated_at, state.lastUpdate.formatClock()))
                    }
                    if (refreshing) add(resources.getString(R.string.widget_refreshing))
                }
                model(
                    appWidgetId, state.favorite, formatter.short(first), updated,
                    updatedRequired = state.mode != WidgetTimeMode.Minutes,
                    dimmed = state.mode == WidgetTimeMode.Dimmed,
                    isDeparture = true,
                    description = spoken.joinToString(", "),
                    refreshDescription = refreshDescription, refreshing = refreshing,
                )
            }
            is WidgetState.NoDeparture -> message(
                appWidgetId, state.favorite, R.string.departure_none, R.string.spoken_none, state.lastUpdate.formatClock(),
                refreshDescription, refreshing,
            )
            is WidgetState.OutOfDate -> message(
                appWidgetId, state.favorite, R.string.widget_out_of_date, R.string.spoken_out_of_date, state.lastUpdate.formatClock(),
                refreshDescription, refreshing, dimmed = true,
            )
            is WidgetState.NotLoaded -> message(
                appWidgetId, state.favorite, R.string.widget_not_loaded, R.string.spoken_no_data, null,
                refreshDescription, refreshing,
            )
            WidgetState.Empty -> WidgetUiModel(
                appWidgetId = appWidgetId,
                lineCode = null,
                stopName = null,
                primaryText = resources.getString(R.string.widget_empty),
                updatedText = null,
                updatedRequired = false,
                dimmed = false,
                isDeparture = false,
                alert = AlertLevel.None,
                alertLabel = null,
                bodyDescription = resources.getString(R.string.widget_empty_spoken),
                refreshDescription = refreshDescription,
                refreshing = refreshing,
                target = WidgetTarget.Configure,
            )
        }
    }

    private fun identity(favorite: WidgetFavorite): String =
        resources.getString(R.string.favorites_item_description, favorite.lineCode, favorite.stopName, favorite.directionLabel)

    private fun message(
        appWidgetId: Int,
        favorite: WidgetFavorite,
        textRes: Int,
        spokenRes: Int,
        lastUpdate: String?,
        refreshDescription: String,
        refreshing: Boolean,
        dimmed: Boolean = false,
    ): WidgetUiModel {
        val spoken = buildList {
            add(identity(favorite))
            alertFormatter.levelSpoken(favorite.alert)?.let(::add)
            add(resources.getString(spokenRes))
            if (refreshing) add(resources.getString(R.string.widget_refreshing))
        }
        return model(
            appWidgetId, favorite, resources.getString(textRes),
            lastUpdate?.let { resources.getString(R.string.widget_updated, it) },
            updatedRequired = false, dimmed = dimmed, isDeparture = false,
            description = spoken.joinToString(", "), refreshDescription = refreshDescription, refreshing = refreshing,
        )
    }

    private fun model(
        appWidgetId: Int,
        favorite: WidgetFavorite,
        primary: String,
        updated: String?,
        updatedRequired: Boolean,
        dimmed: Boolean,
        isDeparture: Boolean,
        description: String,
        refreshDescription: String,
        refreshing: Boolean,
    ) = WidgetUiModel(
        appWidgetId = appWidgetId,
        lineCode = favorite.lineCode,
        stopName = favorite.stopName,
        primaryText = primary,
        updatedText = updated,
        updatedRequired = updatedRequired,
        dimmed = dimmed,
        isDeparture = isDeparture,
        alert = favorite.alert,
        alertLabel = when (favorite.alert) {
            AlertLevel.None -> null
            AlertLevel.Information -> resources.getString(R.string.alert_channel_information)
            AlertLevel.Perturbation -> resources.getString(R.string.alert_channel_perturbation)
        },
        bodyDescription = description,
        refreshDescription = refreshDescription,
        refreshing = refreshing,
        target = WidgetTarget.Favorite(favorite.favoriteId),
    )
}
