package dev.karmakat.tbmieux.domain

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** Affichage de l'heure de passage dans un widget (specs/03 « Problème du temps qui passe »). */
enum class WidgetTimeMode {
    /** Donnée de moins de 5 min : minutes restantes (« 4 min »). */
    Minutes,

    /** Donnée de 5 à 15 min inclus : heure de passage (« 12:08 ») et « màj 12:04 », jamais de compte à rebours périmé. */
    Hours,

    /** Donnée de plus de 15 min : heure de passage, affichage grisé. */
    Dimmed,
}

/** Ce qu'un widget montre d'un favori, indépendamment de l'état de ses passages. La direction n'est affichée qu'aux formats larges (S6) et lue par TalkBack. */
data class WidgetFavorite(
    val favoriteId: Long,
    val lineCode: String,
    val stopName: String,
    val directionLabel: String,
    /** Message actif sur la ligne : avertissement (perturbation), information ou rien. */
    val alert: AlertLevel,
)

/** État de présentation d'un favori dans un widget : pur, sans texte localisé, sans Android. */
sealed interface WidgetState {
    /** Au moins un passage à montrer (au plus [WidgetStateBuilder.MAX_DEPARTURES]). */
    data class Data(
        val favorite: WidgetFavorite,
        val nextDepartures: List<DepartureDisplay>,
        val mode: WidgetTimeMode,
        /** Âge de la donnée au moment du calcul (sert à programmer le redessin à la bascule, voir [nextTimeTransition]). */
        val age: DataAge,
        /** Heure (Europe/Paris) de la dernière actualisation de l'arrêt : « màj HH:mm ». */
        val lastUpdate: LocalTime,
    ) : WidgetState

    /** Donnée fraîche et aucun passage annoncé (nuit, fin de service) : « Aucun passage prévu ». */
    data class NoDeparture(
        val favorite: WidgetFavorite,
        val lastUpdate: LocalTime,
        /** Âge de la donnée : à 5 min l'état devient [OutOfDate] (voir [nextTimeTransition]). */
        val age: DataAge,
    ) : WidgetState

    /** Plus aucun passage à montrer sur une donnée de plus de 5 min : périmée, pas fin de service. */
    data class OutOfDate(val favorite: WidgetFavorite, val lastUpdate: LocalTime) : WidgetState

    /** L'arrêt n'a jamais été actualisé avec succès. */
    data class NotLoaded(val favorite: WidgetFavorite) : WidgetState

    /** Rien en cache pour cet arrêt et la dernière actualisation a échoué (réseau ou serveur) : « Données indisponibles » (≠ « Aucun passage prévu »). */
    data class Unavailable(val favorite: WidgetFavorite) : WidgetState

    /** L'arrêt ou la ligne du favori n'existe plus dans le réseau : « Supprimé du réseau ». Aucune requête réseau pour lui. */
    data class Obsolete(val favorite: WidgetFavorite) : WidgetState

    /** Aucun favori configuré, ou tous les favoris du widget ont été supprimés : « Aucun favori — touchez pour configurer ». */
    data object Empty : WidgetState
}

/** Favori concerné par un état, `null` pour [WidgetState.Empty]. */
val WidgetState.favorite: WidgetFavorite?
    get() = when (this) {
        is WidgetState.Data -> favorite
        is WidgetState.NoDeparture -> favorite
        is WidgetState.OutOfDate -> favorite
        is WidgetState.NotLoaded -> favorite
        is WidgetState.Unavailable -> favorite
        is WidgetState.Obsolete -> favorite
        WidgetState.Empty -> null
    }

/**
 * Construit l'état d'un widget à partir du cache, sans réseau ni Android. Aucune règle de temps n'est dupliquée :
 * [DeparturePresenter] (minutes, heures, théorique `~`, écart), [DataAge] (fraîcheur) et [AlertRules] (messages actifs)
 * sont réutilisés tels quels. « Maintenant » vient de [clock] (injectable).
 */
class WidgetStateBuilder(
    private val clock: Clock,
    private val presenter: DeparturePresenter = DeparturePresenter(),
    private val zone: ZoneId = ParisZone,
) {
    /**
     * Un état par favori configuré, dans l'ordre de [configuredIds]. Un identifiant qui n'est plus dans [favorites] (favori
     * supprimé) est ignoré ; si plus rien ne reste, la liste est `[Empty]`.
     * @param stops contenu du cache par arrêt (un arrêt jamais actualisé est absent).
     * @param coverage lignes déjà récupérées par arrêt depuis le lancement (voir [RefreshDepartures.coverage]) : un favori
     *   ajouté sur un arrêt déjà en cache pour une autre ligne est « non chargé », pas « aucun passage ». Vide : le cache fait foi.
     * @param refreshFailed la dernière actualisation des widgets a échoué : un arrêt sans cache est alors « indisponible » et non « non chargé ».
     */
    fun buildAll(
        configuredIds: List<Long>,
        favorites: List<Favorite>,
        stops: List<StopDepartures>,
        alerts: AlertCacheState,
        coverage: Map<String, Set<String>> = emptyMap(),
        refreshFailed: Boolean = false,
    ): List<WidgetState> {
        val now = clock.instant()
        val byId = favorites.associateBy { it.id }
        val byStop = stops.associateBy { it.stopPointRef }
        val activeAlerts = alerts.alerts.displayable(now, alerts.fetchedAt)
        val levels = activeAlerts.levelByLine()
        val states = configuredIds.distinct().mapNotNull { id ->
            val favorite = byId[id] ?: return@mapNotNull null
            val widgetFavorite = WidgetFavorite(
                favoriteId = favorite.id,
                lineCode = favorite.lineCode,
                stopName = favorite.stopName,
                directionLabel = favorite.directionLabel,
                alert = levels[favorite.lineRef] ?: AlertLevel.None,
            )
            if (favorite.obsolete) return@mapNotNull WidgetState.Obsolete(widgetFavorite)
            val stop = byStop[favorite.stopPointRef]
            val neverFetched = coverage[favorite.stopPointRef]?.let { favorite.lineRef !in it } ?: false
            if (stop == null || neverFetched) {
                return@mapNotNull if (refreshFailed) WidgetState.Unavailable(widgetFavorite) else WidgetState.NotLoaded(widgetFavorite)
            }

            val shown = presenter.presentFavorite(favorite, stop, now, MAX_DEPARTURES)
            val age = checkNotNull(shown.age)
            val lastUpdate = stop.fetchedAt.atZone(zone).toLocalTime().withSecond(0).withNano(0)
            when {
                shown.departures.isNotEmpty() -> WidgetState.Data(widgetFavorite, shown.departures, age.toMode(), age, lastUpdate)
                shown.emptyReason == EmptyReason.NoDeparture -> WidgetState.NoDeparture(widgetFavorite, lastUpdate, age)
                else -> WidgetState.OutOfDate(widgetFavorite, lastUpdate)
            }
        }
        return states.ifEmpty { listOf(WidgetState.Empty) }
    }

    /** État du format compact (1 favori) : le premier favori configuré qui existe encore. */
    fun buildCompact(
        configuredIds: List<Long>,
        favorites: List<Favorite>,
        stops: List<StopDepartures>,
        alerts: AlertCacheState,
        coverage: Map<String, Set<String>> = emptyMap(),
        refreshFailed: Boolean = false,
    ): WidgetState = buildAll(configuredIds, favorites, stops, alerts, coverage, refreshFailed).first()

    private fun DataAge.toMode() = when (freshness) {
        Freshness.Fresh -> WidgetTimeMode.Minutes
        Freshness.Stale -> WidgetTimeMode.Hours
        Freshness.Outdated -> WidgetTimeMode.Dimmed
    }

    companion object {
        /** Passages gardés par favori (le format compact en affiche un seul, le moyen deux : S6). */
        const val MAX_DEPARTURES = 2
    }
}

/**
 * Délai avant le prochain changement d'affichage dû au seul passage du temps, pour programmer un redessin depuis le cache ;
 * `null` si aucun n'est à prévoir :
 * - [WidgetState.Data] : bascule minutes vers heures à 5 min, grisage au-delà de 15 min, et heure de chaque passage affiché
 *   (il disparaît, le suivant prend sa place, ou l'état devient [WidgetState.OutOfDate]) ;
 * - [WidgetState.NoDeparture] : à 5 min, « Aucun passage prévu » devient « Données trop anciennes » ([WidgetState.OutOfDate]).
 */
fun nextTimeTransition(states: List<WidgetState>, now: Instant): Duration? =
    states.flatMap { state ->
        when (state) {
            is WidgetState.Data -> listOf(
                when (state.mode) {
                    WidgetTimeMode.Minutes -> DataAge.FRESH_LIMIT - state.age.age
                    // Grisé seulement au-delà de 15 min (strictement) : une seconde de marge.
                    WidgetTimeMode.Hours -> DataAge.OUTDATED_LIMIT - state.age.age + Duration.ofSeconds(1)
                    WidgetTimeMode.Dimmed -> null
                },
            ) + state.nextDepartures.map { Duration.between(now, it.at) }
            is WidgetState.NoDeparture -> listOf(DataAge.FRESH_LIMIT - state.age.age)
            is WidgetState.OutOfDate, is WidgetState.NotLoaded, is WidgetState.Unavailable, is WidgetState.Obsolete, WidgetState.Empty -> emptyList()
        }
    }.filterNotNull().filter { !it.isNegative && !it.isZero }.minOrNull()
