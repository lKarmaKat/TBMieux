package dev.karmakat.tbmieux.ui.map

/**
 * Toucher sur la carte quand un bus et un arrêt (ou une pastille d'étape) sont sous le doigt : le plus proche du point touché
 * l'emporte ; à égalité, l'arrêt (sinon un bus au terminus le rendrait intouchable). Distances à l'écran, `null` si rien.
 */
fun busIsCloser(busDistance: Float?, otherDistance: Float?): Boolean =
    busDistance != null && (otherDistance == null || busDistance < otherDistance)

/** Indice de l'arrêt le plus proche du point touché (distances à l'écran ; `null` = inconnue) ; à égalité, le premier ; `null` si vide. */
fun nearestIndex(distances: List<Float?>): Int? = distances.indices.minByOrNull { distances[it] ?: Float.MAX_VALUE }
