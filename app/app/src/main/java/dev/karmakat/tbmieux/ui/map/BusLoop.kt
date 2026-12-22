package dev.karmakat.tbmieux.ui.map

import dev.karmakat.tbmieux.domain.BusLayer
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.VehiclePositionSource
import dev.karmakat.tbmieux.domain.visibleFor
import java.time.Clock
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Boucle des positions de bus (specs/12 §3), partagée par la fiche d'arrêt et la carte d'un trajet. Elle ne tourne que tant qu'il y
 * a des couples à suivre : l'écran appelant passe un ensemble vide dès que la carte n'est plus visible. L'âge des positions est
 * réévalué à chaque tour, un appel en échec laisse donc bien expirer les positions précédentes.
 *
 * @param interval `null` ou 0 : pas de boucle ni d'appel (défaut des tests, une boucle infinie empêche `runTest` de finir).
 * @param publish `null` : rien à afficher (arrêt, changement de couples, première lecture en cours).
 */
class BusLoop(
    private val scope: CoroutineScope,
    private val source: VehiclePositionSource?,
    private val clock: Clock,
    private val interval: Duration?,
    private val publish: (BusLayer?) -> Unit,
) {
    private var targets: Set<CoupleKey> = emptySet()
    private var job: Job? = null
    private var selectedId: String? = null
    private var layer: BusLayer? = null

    /** Bus touché sur la carte (bulle) ; le même bus une seconde fois, ou `null` (carte touchée à côté), ferme la bulle. */
    fun tap(id: String?) {
        selectedId = id.takeUnless { it == selectedId }
        val current = layer ?: return
        show(current.copy(selectedId = selectedId, shownAt = clock.instant()))
    }

    private fun show(value: BusLayer?) {
        layer = value
        publish(value)
    }

    /** Couples ligne + sens dont les bus sont à afficher maintenant ; sans effet s'ils n'ont pas changé. */
    fun watch(wanted: Set<CoupleKey>) {
        if (wanted == targets) return
        targets = wanted
        job?.cancel()
        selectedId = null
        show(null)
        val from = source ?: return
        val every = interval?.takeIf { !it.isZero && !it.isNegative } ?: return
        if (wanted.isEmpty()) return
        job = scope.launch {
            while (true) {
                val feed = from.current()
                ensureActive()
                val now = clock.instant()
                val vehicles = wanted.flatMap { feed.positions.visibleFor(it.lineRef, it.directionRef, now) }
                // Un bus qui disparaît referme sa bulle : elle ne se rouvre pas s'il revient.
                if (vehicles.none { it.id == selectedId }) selectedId = null
                show(BusLayer(vehicles, feed.isUnavailable(now), selectedId, now))
                delay(every.toMillis())
            }
        }
    }

    companion object {
        val REFRESH_INTERVAL: Duration = Duration.ofSeconds(20)
    }
}
