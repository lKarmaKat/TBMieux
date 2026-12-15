package dev.karmakat.tbmieux.domain

import java.time.Duration
import java.time.Instant

/** Gravité à signaler pour une ligne : la plus forte des messages actifs qui la concernent. */
enum class AlertLevel {
    None,

    /** Seulement des messages d'information : icône neutre. */
    Information,

    /** Au moins une perturbation : icône d'avertissement. */
    Perturbation,
}

/**
 * Règle « actif » (specs/02, 04) : pas de date de début dans l'API ; sans fin de validité connue le message reste actif
 * tant que le serveur le renvoie ; sinon il l'est strictement avant sa fin (`validUntil > now`).
 */
fun Alert.isActive(now: Instant): Boolean = validUntil == null || validUntil > now

fun List<Alert>.active(now: Instant): List<Alert> = filter { it.isActive(now) }

/** Un message sans fin de validité n'est plus crédible quand la dernière récupération réussie a plus de 24 h. */
val ALERT_NO_END_MAX_AGE: Duration = Duration.ofHours(24)

/**
 * Messages à signaler (indicateurs E1, section E3) : actifs à [now], sauf ceux SANS fin de validité quand le cache date
 * de plus de 24 h (strictement) à [fetchedAt] ; un cache daté du futur (horloge reculée) n'est pas considéré comme vieux.
 */
fun List<Alert>.displayable(now: Instant, fetchedAt: Instant?): List<Alert> {
    val tooOldForOpenEnded = fetchedAt != null && Duration.between(fetchedAt, now) > ALERT_NO_END_MAX_AGE
    return filter { it.isActive(now) && !(tooOldForOpenEnded && it.validUntil == null) }
}

/**
 * Tri d'affichage : Perturbation avant Information, puis par ligne (tri naturel des codes, [codeOf] donne le code d'une
 * ligne), puis par identifiant du message (identifiant de ligne en dernier recours pour un ordre total).
 */
fun alertComparator(codeOf: (String) -> String): Comparator<Alert> =
    compareBy<Alert> { it.channel.ordinal }
        .thenComparator { a, b -> LineCodeComparator.compare(codeOf(a.lineRef), codeOf(b.lineRef)) }
        .thenBy { it.id }
        .thenBy { it.lineRef }

/** Gravité par ligne, d'après des messages **déjà filtrés** sur leur activité. */
fun List<Alert>.levelByLine(): Map<String, AlertLevel> =
    groupBy { it.lineRef }.mapValues { (_, alerts) ->
        if (alerts.any { it.channel == AlertChannel.Perturbation }) AlertLevel.Perturbation else AlertLevel.Information
    }

/**
 * Nombre de perturbations (messages distincts, un message sur plusieurs lignes comptant une fois) actives sur les lignes
 * [lineRefs] ; d'après des messages déjà filtrés sur leur activité.
 */
fun List<Alert>.perturbationCount(lineRefs: Set<String>): Int =
    filter { it.channel == AlertChannel.Perturbation && it.lineRef in lineRefs }.map { it.id }.distinct().size

/** Titre à afficher : le texte court, à défaut la première ligne du texte long, à défaut `null`. */
val Alert.title: String? get() = shortText ?: longText?.lineSequence()?.firstOrNull { it.isNotBlank() }

/** Détail dépliable : le texte long s'il apporte quelque chose de plus que le titre. */
val Alert.details: String? get() = longText?.takeIf { it != title }

/**
 * Code de ligne de repli quand la ligne est absente du référentiel (ex. `bordeaux:Line:460:LOC` donne « 460 ») ;
 * `null` si l'identifiant n'a pas la forme attendue.
 */
fun fallbackLineCode(lineRef: String): String? {
    val part = lineRef.split(':').takeIf { it.size >= 3 && it[1].equals("Line", ignoreCase = true) }?.get(2)?.trim()
    return part?.takeIf { it.isNotEmpty() }?.let { it.trimStart('0').ifEmpty { "0" } }
}
