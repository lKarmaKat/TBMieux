package dev.karmakat.tbmieux.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** Fuseau d'affichage : toutes les heures de l'API sont en UTC, l'affichage se fait en heure de Paris. */
val ParisZone: ZoneId = ZoneId.of("Europe/Paris")

/** Ancienneté d'une donnée (voir specs/03 « Problème du temps qui passe » et specs/02 « Gestion des erreurs »). */
enum class Freshness {
    /** Moins de 5 min : compte à rebours en minutes. */
    Fresh,

    /** De 5 à 15 min inclus : heures de passage à la place des minutes (jamais de compte à rebours périmé). */
    Stale,

    /** Plus de 15 min : heures de passage et affichage grisé. */
    Outdated,
}

data class DataAge(val age: Duration, val freshness: Freshness) {
    /** Âge en minutes entières (arrondi inférieur). */
    val minutes: Long get() = age.toMinutes()

    /** Vrai si les minutes restantes ne doivent plus être affichées (heures de passage à la place). */
    val showClockTimes: Boolean get() = freshness != Freshness.Fresh

    /** Vrai si la donnée doit être grisée. */
    val dimmed: Boolean get() = freshness == Freshness.Outdated

    companion object {
        val FRESH_LIMIT: Duration = Duration.ofMinutes(5)
        val OUTDATED_LIMIT: Duration = Duration.ofMinutes(15)

        /**
         * Âge de [reference] (`ResponseTimestamp` du serveur) à l'instant [now]. Un âge négatif (horloge de
         * l'appareil en retard sur celle du serveur) est ramené à zéro. Réutilisé par les widgets (S6).
         */
        fun of(reference: Instant, now: Instant): DataAge = classify(sinceReference(reference, now), forceStale = false)

        /**
         * Âge d'un arrêt en cache, robuste à une horloge d'appareil qui dérive : le plus grand de « maintenant − heure du
         * serveur » et « maintenant − instant de réception » ; si ces deux horloges s'écartent de plus de 60 s,
         * la donnée est au moins [Freshness.Stale] (heures de passage seulement, jamais de compte à rebours).
         */
        fun of(responseAt: Instant?, fetchedAt: Instant, now: Instant): DataAge {
            val sinceFetch = sinceReference(fetchedAt, now)
            if (responseAt == null) return classify(sinceFetch, forceStale = false)
            val skew = Duration.between(fetchedAt, responseAt).abs()
            return classify(maxOf(sinceFetch, sinceReference(responseAt, now)), forceStale = skew > CLOCK_SKEW_LIMIT)
        }

        val CLOCK_SKEW_LIMIT: Duration = Duration.ofSeconds(60)

        private fun sinceReference(reference: Instant, now: Instant): Duration =
            Duration.between(reference, now).let { if (it.isNegative) Duration.ZERO else it }

        private fun classify(age: Duration, forceStale: Boolean): DataAge {
            val freshness = when {
                forceStale && age <= OUTDATED_LIMIT -> Freshness.Stale
                age < FRESH_LIMIT -> Freshness.Fresh
                age <= OUTDATED_LIMIT -> Freshness.Stale
                else -> Freshness.Outdated
            }
            return DataAge(age, freshness)
        }
    }
}

/** Libellé de l'heure d'un passage. */
sealed interface TimeLabel {
    /** Moins d'une minute restante. */
    data object Approaching : TimeLabel

    /** De 1 à 59 minutes restantes (arrondi inférieur). */
    data class Minutes(val minutes: Int) : TimeLabel

    /** Heure de passage (Europe/Paris) : ≥ 60 min, donnée ancienne ou horaire théorique seul. */
    data class Clock(val time: LocalTime) : TimeLabel
}

/** Modèle d'affichage d'un passage, sans aucun texte localisé. */
data class DepartureDisplay(
    val journeyRef: String?,
    val directionName: String?,
    val label: TimeLabel,
    /** Heure de passage (prévue, sinon théorique) en heure de Paris : toujours renseignée. */
    val clockTime: LocalTime,
    /** Instant exact du passage (prévu, sinon théorique) : sert à programmer le redessin à l'heure où il disparaît. */
    val at: Instant,
    /** Minutes restantes (arrondi inférieur) au moment du calcul ; toujours ≥ 0. */
    val minutesAway: Int,
    /** Faux si seul l'horaire théorique est connu : ne jamais le présenter comme du temps réel. */
    val realTime: Boolean,
    /** Écart prévu − théorique en minutes entières (+ : retard, − : avance) ; `null` si |écart| < 1 min ou inconnu. */
    val deviationMinutes: Int?,
    val destinationName: String? = null,
)

/** « HH:mm » indépendant de la langue du système. */
fun LocalTime.formatClock(): String = "%02d:%02d".format(hour, minute)

enum class EmptyReason {
    /** Donnée fraîche (< 5 min) et aucun passage annoncé (nuit, fin de service). */
    NoDeparture,

    /** Plus aucun passage à montrer sur une donnée de plus de 5 min (ou dont tous les passages sont échus) : périmée, pas service terminé. */
    OutOfDate,
}

/** Passages d'un favori, prêts à afficher. */
data class FavoriteDepartures(
    /** Faux tant que l'arrêt n'a jamais été actualisé avec succès. */
    val hasData: Boolean,
    val departures: List<DepartureDisplay>,
    val age: DataAge?,
    /** Voir [isDirectionSuspect]. */
    val directionSuspect: Boolean,
    /** Renseigné seulement si [hasData] et [departures] est vide. */
    val emptyReason: EmptyReason?,
) {
    companion object {
        val NoData = FavoriteDepartures(hasData = false, departures = emptyList(), age = null, directionSuspect = false, emptyReason = null)
    }
}

/** Contenu du cache pour un arrêt. */
data class StopDepartures(
    val stopPointRef: String,
    /** `ResponseTimestamp` du serveur ; `null` si absent de la réponse. */
    val responseAt: Instant?,
    /** Instant (horloge de l'appareil) de l'écriture en cache. */
    val fetchedAt: Instant,
    val departures: List<Departure>,
) {
}

/**
 * Le favori est « sens à vérifier » si, à son arrêt, la ligne a des passages en cache mais aucun dans la direction
 * du favori alors qu'une autre direction apparaît (direction mémorisée à tort à la création du favori).
 * Aucun passage pour la ligne (nuit) : pas de signalement. Calcul pur : aucune écriture.
 */
fun isDirectionSuspect(favorite: Favorite, cached: List<Departure>): Boolean {
    val ofLine = cached.filter { it.lineRef == favorite.lineRef }
    return ofLine.isNotEmpty() && ofLine.none { it.directionRef == favorite.directionRef }
}

/**
 * Règles d'affichage des temps (specs/02 « Règles d'affichage des temps »). Pure : « maintenant » est fourni par
 * l'appelant (horloge injectable), aucun accès à Android ni au réseau.
 */
class DeparturePresenter(private val zone: ZoneId = ParisZone) {

    /** Heure retenue pour un passage : prévue (temps réel), sinon théorique. */
    private fun Departure.target(): Instant? = expectedAt ?: aimedAt

    /**
     * Modèle d'affichage de [departure] à l'instant [now], ou `null` s'il est échu (≤ 0 s restante) ou sans heure.
     * @param showClockTimes remplace les minutes par l'heure de passage (donnée de plus de 5 min).
     */
    fun present(departure: Departure, now: Instant, showClockTimes: Boolean = false): DepartureDisplay? {
        val target = departure.target() ?: return null
        val remaining = Duration.between(now, target)
        if (remaining.isNegative || remaining.isZero) return null

        val realTime = departure.expectedAt != null
        val minutesAway = (remaining.toMillis() / MILLIS_PER_MINUTE).toInt()
        val clock = target.atZone(zone).toLocalTime().withSecond(0).withNano(0)
        val label = when {
            !realTime || showClockTimes || minutesAway >= 60 -> TimeLabel.Clock(clock)
            minutesAway < 1 -> TimeLabel.Approaching
            else -> TimeLabel.Minutes(minutesAway)
        }
        val deviation = if (departure.expectedAt != null && departure.aimedAt != null) {
            // Troncature vers zéro : 1 min 50 s de retard s'affiche « +1 min », 59 s n'affiche rien.
            (Duration.between(departure.aimedAt, departure.expectedAt).toMillis() / MILLIS_PER_MINUTE).toInt().takeIf { it != 0 }
        } else {
            null
        }
        return DepartureDisplay(
            journeyRef = departure.journeyRef,
            directionName = departure.directionName,
            destinationName = departure.destinationName,
            label = label,
            clockTime = clock,
            at = target,
            minutesAway = minutesAway,
            realTime = realTime,
            deviationMinutes = deviation,
        )
    }

    /** Passages à afficher à l'instant [now], échus exclus, triés par heure, au plus [limit]. */
    fun presentAll(departures: List<Departure>, now: Instant, showClockTimes: Boolean = false, limit: Int = Int.MAX_VALUE): List<DepartureDisplay> =
        departures
            .mapNotNull { departure -> present(departure, now, showClockTimes)?.let { departure to it } }
            .sortedWith(compareBy({ it.first.target() }, { it.first.aimedAt }))
            .map { it.second }
            .take(limit)

    /** Âge de la donnée d'un arrêt, ou `null` si l'arrêt n'a jamais été actualisé. */
    fun ageOf(stop: StopDepartures?, now: Instant): DataAge? = stop?.let { DataAge.of(it.responseAt, it.fetchedAt, now) }

    /**
     * Tout ce qu'il faut afficher pour [favorite] : passages de sa ligne et de sa direction (au plus [limit]),
     * âge de la donnée, indicateur « sens à vérifier ». [stop] est `null` si l'arrêt n'a jamais été actualisé.
     */
    fun presentFavorite(favorite: Favorite, stop: StopDepartures?, now: Instant, limit: Int): FavoriteDepartures {
        if (stop == null) return FavoriteDepartures.NoData
        val age = checkNotNull(ageOf(stop, now))
        val matching = stop.departures.filter { it.lineRef == favorite.lineRef && it.directionRef == favorite.directionRef }
        val shown = presentAll(matching, now, showClockTimes = age.showClockTimes, limit = limit)
        // « Aucun passage prévu » seulement sur une donnée fraîche et réellement vide : la purge des échus ne doit pas
        // faire croire à une fin de service sur une vieille donnée.
        val emptyReason = when {
            shown.isNotEmpty() -> null
            age.freshness == Freshness.Fresh && matching.isEmpty() -> EmptyReason.NoDeparture
            else -> EmptyReason.OutOfDate
        }
        return FavoriteDepartures(
            hasData = true,
            departures = shown,
            age = age,
            directionSuspect = isDirectionSuspect(favorite, stop.departures),
            emptyReason = emptyReason,
        )
    }

    private companion object {
        const val MILLIS_PER_MINUTE = 60_000L
    }
}
