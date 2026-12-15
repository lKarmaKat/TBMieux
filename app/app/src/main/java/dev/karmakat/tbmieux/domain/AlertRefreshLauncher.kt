package dev.karmakat.tbmieux.domain

import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Actualisation des messages en arrière-plan d'un écran (E1, E3), partagée par leurs ViewModels : dans une coroutine à
 * part, pour que l'échec des messages (résultat `Failed` ou erreur imprévue) n'affecte jamais celui des passages ;
 * une seule actualisation à la fois par écran (les rafales d'appels pendant qu'une est en cours sont ignorées) ; le
 * plafond de 5 min et le plancher de 5 s relèvent de [RefreshAlerts]. L'annulation n'est jamais avalée.
 */
class AlertRefreshLauncher(private val refreshAlerts: RefreshAlerts) {
    private val running = AtomicBoolean(false)

    fun launch(scope: CoroutineScope, force: Boolean) {
        if (!running.compareAndSet(false, true)) return
        scope.launch {
            try {
                refreshAlerts(force = force)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Cache conservé ; l'écran des perturbations (E4) est celui qui signale les échecs.
            } finally {
                running.set(false)
            }
        }
    }
}
