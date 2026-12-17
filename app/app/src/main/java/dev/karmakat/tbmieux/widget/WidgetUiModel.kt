package dev.karmakat.tbmieux.widget

import android.content.res.Resources
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.AlertLevel
import dev.karmakat.tbmieux.domain.WidgetFavorite
import dev.karmakat.tbmieux.domain.WidgetState
import dev.karmakat.tbmieux.domain.favorite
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

/** Un passage suivant le premier, affiché en plus petit dans le widget compact (texte déjà résolu, mêmes indicateurs que le premier). */
data class NextPassage(
    val text: String,
    val theoretical: Boolean = false,
    val approaching: Boolean = false,
    val late: Boolean = false,
)

/**
 * Tout ce que la mise en page du widget compact affiche, avec les textes déjà résolus : la composition Glance ne contient
 * aucune règle, ce qui la rend triviale à tester et laisse la logique dans des fonctions pures.
 */
data class WidgetUiModel(
    val appWidgetId: Int,
    /** `null` : état « aucun favori ». */
    val lineCode: String?,
    val stopName: String?,
    /** Direction (« TALENCE Peixotto »), affichée après l'arrêt sur la ligne du haut ; `null` sans favori. */
    val directionLabel: String? = null,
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
    /** Le passage affiché est un horaire théorique seul : icône « pas de suivi » + heure en petit (le texte n'a plus de « ~ »). */
    val primaryTheoretical: Boolean = false,
    /** Le passage affiché est « À l'approche » : icône bus + chevrons devant le texte. */
    val primaryApproaching: Boolean = false,
    /** Le passage affiché est en retard (heure estimée) : icône « retard » devant le texte. */
    val primaryLate: Boolean = false,
    /** Passages après le premier (au plus deux), affichés seulement quand la largeur le permet ; vide pour un message. */
    val nextPassages: List<NextPassage> = emptyList(),
    val alert: AlertLevel,
    /** Libellé de l'icône d'alerte (« Perturbation », « Information ») ; `null` sans alerte. */
    val alertLabel: String?,
    /** Description unique du corps du widget pour TalkBack. */
    val bodyDescription: String,
    val refreshDescription: String,
    val refreshing: Boolean,
    val target: WidgetTarget,
    /** La dernière actualisation demandée a échoué : [updatedText] est le message d'échec, affiché en rouge. */
    val refreshFailed: Boolean = false,
)

/** Une ligne de la liste des formats moyen et grand : un favori, ses deux prochains passages (ou un message). */
data class WidgetRowModel(
    val favoriteId: Long,
    val lineCode: String,
    val stopName: String,
    val directionLabel: String,
    /** Au plus trois passages (« 4 min », « 12 min » ou heures) ; vide quand [message] est renseigné. */
    val passages: List<String>,
    /** Parallèle à [passages] : vrai pour un horaire théorique seul (icône « pas de suivi » + heure en petit). */
    val theoretical: List<Boolean> = emptyList(),
    /** Parallèle à [passages] : vrai pour « À l'approche » (icône bus + chevrons). */
    val approaching: List<Boolean> = emptyList(),
    /** Parallèle à [passages] : vrai pour un passage en retard (icône « retard »). */
    val late: List<Boolean> = emptyList(),
    /** « Aucun passage prévu », « Non chargé », « Données anciennes » ; `null` quand il y a des passages. */
    val message: String?,
    val dimmed: Boolean,
    /** « màj 12:54 » : seulement pour une donnée de plus de 5 min (heures ou message sans passage) ; `null` sinon. */
    val updatedText: String? = null,
    val alert: AlertLevel,
    /** Description unique de la ligne pour TalkBack (identité, perturbation, passages, ancienneté) : la ligne est une seule cible. */
    val description: String,
)

/** Contenu des formats moyen et grand : une ligne par favori configuré (jamais vide ; l'état « aucun favori » reste le format compact). */
data class WidgetListUiModel(
    val appWidgetId: Int,
    val rows: List<WidgetRowModel>,
    /** « màj 12:54 » : l'actualisation la plus ancienne parmi les favoris (jamais plus fraîche que la réalité) ; `null` si rien n'est chargé. */
    val updatedText: String?,
    /** Lecture vocale de [updatedText] (« données mises à jour à 12:54 ») ; `null` si [updatedText] l'est. */
    val updatedSpoken: String?,
    /** Description de la zone « mise à jour », qui ouvre l'application (E1). */
    val headerDescription: String,
    val refreshDescription: String,
    val refreshing: Boolean,
    /** La dernière actualisation demandée par le bouton a échoué : [updatedText] le dit, en bas du widget. */
    val refreshFailed: Boolean = false,
)

/** Les deux présentations d'un même widget ; la mise en page choisit selon la taille réellement donnée. */
data class WidgetModels(val compact: WidgetUiModel, val list: WidgetListUiModel)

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
                    primaryTheoretical = formatter.isTheoretical(first),
                    primaryApproaching = formatter.isApproaching(first),
                    primaryLate = formatter.isLate(first),
                    nextPassages = state.nextDepartures.drop(1).map {
                        NextPassage(formatter.short(it), formatter.isTheoretical(it), formatter.isApproaching(it), formatter.isLate(it))
                    },
                    description = spoken.joinToString(", "),
                    refreshDescription = refreshDescription, refreshing = refreshing,
                )
            }
            is WidgetState.NoDeparture -> message(
                appWidgetId, state.favorite, R.string.departure_none, R.string.spoken_none, state.lastUpdate.formatClock(),
                refreshDescription, refreshing,
            )
            // Plus aucun passage exploitable et donnée de plus de 5 min : même message qu'une donnée fraîche, avec « màj » en plus.
            is WidgetState.OutOfDate -> message(
                appWidgetId, state.favorite, R.string.departure_none, R.string.spoken_none, state.lastUpdate.formatClock(),
                refreshDescription, refreshing, dimmed = true, updatedRequired = true,
            )
            is WidgetState.NotLoaded -> message(
                appWidgetId, state.favorite, R.string.widget_not_loaded, R.string.spoken_no_data, null,
                refreshDescription, refreshing,
            )
            is WidgetState.Unavailable -> message(
                appWidgetId, state.favorite, R.string.widget_unavailable, R.string.spoken_unavailable, null,
                refreshDescription, refreshing,
            )
            is WidgetState.Obsolete -> message(
                appWidgetId, state.favorite, R.string.widget_obsolete, R.string.spoken_obsolete, null,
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

    /**
     * @param refreshFailed la dernière actualisation demandée par le bouton a échoué (réseau, délai) : la zone « màj » le dit,
     * les dernières données restent affichées. Sans effet pendant une actualisation.
     */
    fun createModels(appWidgetId: Int, states: List<WidgetState>, refreshing: Boolean, refreshFailed: Boolean = false): WidgetModels {
        val compact = create(appWidgetId, states.first(), refreshing)
        val list = createList(appWidgetId, states, refreshing)
        if (!refreshFailed || refreshing || states.first() == WidgetState.Empty) return WidgetModels(compact, list)
        val failed = resources.getString(R.string.widget_refresh_failed)
        val failedSpoken = resources.getString(R.string.spoken_widget_refresh_failed)
        return WidgetModels(
            compact = compact.copy(
                updatedText = failed, updatedRequired = true, refreshFailed = true,
                bodyDescription = listOf(compact.bodyDescription, failedSpoken).joinToString(", "),
            ),
            list = list.copy(
                updatedText = failed, updatedSpoken = failedSpoken, refreshFailed = true,
                headerDescription = listOf(resources.getString(R.string.widget_open_app), failedSpoken).joinToString(", "),
            ),
        )
    }

    /** Modèle des formats moyen et grand : une ligne par état ayant un favori ([WidgetState.Empty] est ignoré). */
    fun createList(appWidgetId: Int, states: List<WidgetState>, refreshing: Boolean): WidgetListUiModel {
        val refreshDescription = resources.getString(if (refreshing) R.string.widget_refreshing else R.string.widget_refresh)
        val rows = states.mapNotNull(::row)
        val oldest = states.mapNotNull(::lastUpdateOf).minOrNull()
        val updatedSpoken = oldest?.let { resources.getString(R.string.spoken_widget_updated_at, it.formatClock()) }
        val open = resources.getString(R.string.widget_open_app)
        return WidgetListUiModel(
            appWidgetId = appWidgetId,
            rows = rows,
            updatedText = oldest?.let { resources.getString(R.string.widget_updated, it.formatClock()) },
            updatedSpoken = updatedSpoken,
            headerDescription = listOfNotNull(open, updatedSpoken).joinToString(", "),
            refreshDescription = refreshDescription,
            refreshing = refreshing,
        )
    }

    private fun lastUpdateOf(state: WidgetState) = when (state) {
        is WidgetState.Data -> state.lastUpdate
        is WidgetState.NoDeparture -> state.lastUpdate
        is WidgetState.OutOfDate -> state.lastUpdate
        is WidgetState.NotLoaded, is WidgetState.Unavailable, is WidgetState.Obsolete, WidgetState.Empty -> null
    }

    private fun row(state: WidgetState): WidgetRowModel? {
        val favorite = state.favorite ?: return null
        val spoken = mutableListOf(identity(favorite))
        alertFormatter.levelSpoken(favorite.alert)?.let(spoken::add)
        var passages = emptyList<String>()
        var theoretical = emptyList<Boolean>()
        var approaching = emptyList<Boolean>()
        var late = emptyList<Boolean>()
        var message: String? = null
        var dimmed = false
        var updated: String? = null
        when (state) {
            is WidgetState.Data -> {
                passages = state.nextDepartures.map(formatter::short)
                theoretical = state.nextDepartures.map(formatter::isTheoretical)
                approaching = state.nextDepartures.map(formatter::isApproaching)
                late = state.nextDepartures.map(formatter::isLate)
                state.nextDepartures.forEachIndexed { index, departure ->
                    val text = formatter.spoken(departure, first = index == 0)
                    spoken += resources.getString(if (index == 0) R.string.spoken_next else R.string.spoken_then, text)
                }
                if (state.mode != WidgetTimeMode.Minutes) {
                    spoken += resources.getString(R.string.spoken_widget_updated_at, state.lastUpdate.formatClock())
                }
                dimmed = state.mode == WidgetTimeMode.Dimmed
                if (state.mode != WidgetTimeMode.Minutes) updated = resources.getString(R.string.widget_updated, state.lastUpdate.formatClock())
            }
            is WidgetState.NoDeparture -> {
                message = resources.getString(R.string.departure_none)
                spoken += resources.getString(R.string.spoken_none)
            }
            is WidgetState.OutOfDate -> {
                // Même message qu'une donnée fraîche sans passage, avec « màj » : plus de « Données anciennes ».
                message = resources.getString(R.string.departure_none)
                spoken += resources.getString(R.string.spoken_none)
                spoken += resources.getString(R.string.spoken_widget_updated_at, state.lastUpdate.formatClock())
                updated = resources.getString(R.string.widget_updated, state.lastUpdate.formatClock())
                dimmed = true
            }
            is WidgetState.NotLoaded -> {
                message = resources.getString(R.string.widget_not_loaded)
                spoken += resources.getString(R.string.spoken_no_data)
            }
            is WidgetState.Unavailable -> {
                message = resources.getString(R.string.widget_unavailable)
                spoken += resources.getString(R.string.spoken_unavailable)
            }
            is WidgetState.Obsolete -> {
                message = resources.getString(R.string.widget_obsolete)
                spoken += resources.getString(R.string.spoken_obsolete)
                dimmed = true
            }
            WidgetState.Empty -> return null
        }
        return WidgetRowModel(
            favoriteId = favorite.favoriteId,
            lineCode = favorite.lineCode,
            stopName = favorite.stopName,
            directionLabel = favorite.directionLabel,
            passages = passages,
            theoretical = theoretical,
            approaching = approaching,
            late = late,
            message = message,
            dimmed = dimmed,
            updatedText = updated,
            alert = favorite.alert,
            description = spoken.joinToString(", "),
        )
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
        updatedRequired: Boolean = false,
    ): WidgetUiModel {
        val spoken = buildList {
            add(identity(favorite))
            alertFormatter.levelSpoken(favorite.alert)?.let(::add)
            add(resources.getString(spokenRes))
            if (updatedRequired && lastUpdate != null) add(resources.getString(R.string.spoken_widget_updated_at, lastUpdate))
            if (refreshing) add(resources.getString(R.string.widget_refreshing))
        }
        return model(
            appWidgetId, favorite, resources.getString(textRes),
            lastUpdate?.let { resources.getString(R.string.widget_updated, it) },
            updatedRequired = updatedRequired, dimmed = dimmed, isDeparture = false,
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
        primaryTheoretical: Boolean = false,
        primaryApproaching: Boolean = false,
        primaryLate: Boolean = false,
        nextPassages: List<NextPassage> = emptyList(),
        description: String,
        refreshDescription: String,
        refreshing: Boolean,
    ) = WidgetUiModel(
        appWidgetId = appWidgetId,
        lineCode = favorite.lineCode,
        stopName = favorite.stopName,
        directionLabel = favorite.directionLabel,
        primaryText = primary,
        updatedText = updated,
        updatedRequired = updatedRequired,
        dimmed = dimmed,
        isDeparture = isDeparture,
        primaryTheoretical = primaryTheoretical,
        primaryApproaching = primaryApproaching,
        primaryLate = primaryLate,
        nextPassages = nextPassages,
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
