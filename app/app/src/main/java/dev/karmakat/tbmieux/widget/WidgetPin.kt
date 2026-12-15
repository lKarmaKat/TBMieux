package dev.karmakat.tbmieux.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Issue d'une demande d'épinglage d'un widget (« Ajouter un widget » de l'écran E3). */
enum class PinResult {
    /** Le lanceur affiche sa boîte de dialogue de confirmation ; la configuration s'ouvre ensuite. */
    Requested,

    /** Le lanceur ne sait pas épingler : l'utilisateur utilise le sélecteur de widgets. */
    Unsupported,

    /** Le système a refusé ou une erreur est survenue. */
    Failed,
}

/** Demande à Android d'épingler un widget pour un favori. */
interface WidgetPinner {
    suspend fun requestPin(favoriteId: Long): PinResult
}

/** Aucun épinglage possible (valeur par défaut des écrans testés sans système). */
object NoWidgetPinner : WidgetPinner {
    override suspend fun requestPin(favoriteId: Long): PinResult = PinResult.Unsupported
}

/**
 * Favori d'où vient une demande d'épinglage, en attente de la configuration du nouveau widget. `requestPinAppWidget` ne
 * transmet pas d'extras à l'activité de configuration : on garde le favori en mémoire pour la durée de la boîte de dialogue
 * système ([TTL]). Le premier widget configuré ensuite (sans configuration existante) le consomme, une seule fois.
 */
interface PendingWidgetPin {
    fun set(favoriteId: Long, at: Instant)
    fun consume(now: Instant): Long?
    fun clear()

    companion object {
        val TTL: Duration = Duration.ofMinutes(10)
    }
}

class InMemoryPendingWidgetPin : PendingWidgetPin {
    private data class Pending(val favoriteId: Long, val at: Instant)

    @Volatile
    private var pending: Pending? = null

    override fun set(favoriteId: Long, at: Instant) {
        pending = Pending(favoriteId, at)
    }

    override fun consume(now: Instant): Long? {
        val taken = synchronized(this) { pending.also { pending = null } } ?: return null
        val age = Duration.between(taken.at, now)
        return taken.favoriteId.takeIf { !age.isNegative && age <= PendingWidgetPin.TTL }
    }

    override fun clear() {
        pending = null
    }
}

/** Implémentation système : `AppWidgetManager.requestPinAppWidget` (appels binder hors du thread principal). */
class SystemWidgetPinner(
    private val context: Context,
    private val pending: PendingWidgetPin,
    private val clock: Clock,
) : WidgetPinner {
    override suspend fun requestPin(favoriteId: Long): PinResult = withContext(Dispatchers.IO) {
        try {
            val manager = AppWidgetManager.getInstance(context)
            if (!manager.isRequestPinAppWidgetSupported) return@withContext PinResult.Unsupported
            // Posé AVANT la demande : la configuration peut s'ouvrir dès la confirmation de l'utilisateur.
            pending.set(favoriteId, clock.instant())
            val accepted = manager.requestPinAppWidget(ComponentName(context, TbmieuxWidgetReceiver::class.java), null, null)
            if (accepted) {
                PinResult.Requested
            } else {
                pending.clear()
                PinResult.Failed
            }
        } catch (e: CancellationException) {
            pending.clear()
            throw e
        } catch (_: Exception) {
            pending.clear()
            PinResult.Failed
        }
    }
}
