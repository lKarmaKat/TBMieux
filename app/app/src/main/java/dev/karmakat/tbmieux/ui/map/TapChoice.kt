package dev.karmakat.tbmieux.ui.map

/**
 * Toucher sur la carte quand un bus et un arrêt (ou une pastille d'étape) sont sous le doigt : le plus proche du point touché
 * l'emporte ; à égalité, l'arrêt (sinon un bus au terminus le rendrait intouchable). Distances à l'écran, `null` si rien.
 */
fun busIsCloser(busDistance: Float?, otherDistance: Float?): Boolean =
    busDistance != null && (otherDistance == null || busDistance < otherDistance)
