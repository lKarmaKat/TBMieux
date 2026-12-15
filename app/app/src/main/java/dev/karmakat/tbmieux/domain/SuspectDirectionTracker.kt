package dev.karmakat.tbmieux.domain

import java.time.Instant

/**
 * Confirme le signalement « sens à vérifier » seulement après [requiredRefreshes] actualisations successives du même
 * arrêt montrant la même anomalie ([isDirectionSuspect] reste pur et sans mémoire). Le compteur est en mémoire (non
 * persisté) et partagé par les écrans, pour que la liste et le détail affichent la même chose ; il repart de zéro
 * quand la direction du favori réapparaît, quand l'anomalie disparaît (ex. aucun passage de la ligne la nuit) ou
 * quand le processus est relancé. Une même actualisation lue plusieurs fois (ticker) ne compte qu'une fois.
 */
class SuspectDirectionTracker(private val requiredRefreshes: Int = 2) {
    private class Entry(val fetchedAt: Instant, val streak: Int)

    private val entries = HashMap<Triple<String, String, String>, Entry>()

    @Synchronized
    fun confirm(favorite: Favorite, stop: StopDepartures?, suspect: Boolean): Boolean {
        val key = Triple(favorite.stopPointRef, favorite.lineRef, favorite.directionRef)
        if (stop == null || !suspect) {
            entries.remove(key)
            return false
        }
        val previous = entries[key]
        val streak = when {
            previous == null -> 1
            previous.fetchedAt == stop.fetchedAt -> previous.streak
            else -> previous.streak + 1
        }
        entries[key] = Entry(stop.fetchedAt, streak)
        return streak >= requiredRefreshes
    }

    /** Remplace l'indicateur brut du présentateur par l'indicateur confirmé. */
    fun apply(favorite: Favorite, stop: StopDepartures?, departures: FavoriteDepartures): FavoriteDepartures =
        departures.copy(directionSuspect = confirm(favorite, stop, departures.directionSuspect))
}
