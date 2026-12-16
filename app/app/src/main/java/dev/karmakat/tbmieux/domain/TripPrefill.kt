package dev.karmakat.tbmieux.domain

/**
 * Début d'étape transmis par la carte à l'édition d'un nouveau trajet (« + Trajet », « Ajouter à un trajet », specs/09 §3.3 et §3.4) :
 * arrêt de montée, ligne et sens. L'utilisateur choisit seulement « Descendre à ».
 */
data class TripPrefill(val boardStopRef: String, val lineRef: String, val directionRef: String)
