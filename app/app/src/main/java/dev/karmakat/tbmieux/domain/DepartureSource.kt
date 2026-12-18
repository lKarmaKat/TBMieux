package dev.karmakat.tbmieux.domain

/** Source des passages (stop-monitoring) ; peut lever une exception en cas d'erreur réseau. */
fun interface DepartureSource {
    suspend fun fetch(stopPointRef: String, lineRef: String?): DepartureBatch
}

/**
 * Source qui sait limiter la lecture des retards (`estimated-timetable`) à certaines lignes sans filtrer `stop-monitoring` :
 * toutes les lignes du quai sont renvoyées, mais les retards ne sont complétés que pour [delayLines].
 */
interface DelayScopedDepartureSource : DepartureSource {
    suspend fun fetchDelayScoped(stopPointRef: String, delayLines: Set<String>): DepartureBatch
}

/** Âge maximal d'un retard repris du cache précédent ([mergeCachedDelays]) : la limite « donnée périmée » de [DataAge], 15 min. */
val MERGED_DELAY_MAX_AGE = DataAge.OUTDATED_LIMIT

/**
 * Fusion des retards : un passage frais d'une ligne hors [favoriteLines] sans temps réel reprend l'heure prévue du même passage
 * (même `journeyRef`) dans [previous] (dernière écriture complète du quai, celle de la carte), seulement si cette écriture a au plus
 * [MERGED_DELAY_MAX_AGE] ; une course absente de [fresh] n'est jamais reprise (pas de passage fantôme), une course inconnue du
 * cache précédent reste théorique.
 */
fun mergeCachedDelays(fresh: List<Departure>, previous: StopDepartures?, favoriteLines: Set<String>, now: java.time.Instant): List<Departure> {
    if (previous == null) return fresh
    val age = DataAge.of(previous.responseAt, previous.fetchedAt, now)
    if (age.age > MERGED_DELAY_MAX_AGE) return fresh
    val delayed = previous.departures.filter { it.journeyRef != null && it.expectedAt != null }.associateBy { it.journeyRef }
    return fresh.map { d ->
        if (d.lineRef in favoriteLines || d.expectedAt != null || d.journeyRef == null) return@map d
        val before = delayed[d.journeyRef] ?: return@map d
        if (before.lineRef != d.lineRef || before.directionRef != d.directionRef) d else d.copy(expectedAt = before.expectedAt)
    }
}
