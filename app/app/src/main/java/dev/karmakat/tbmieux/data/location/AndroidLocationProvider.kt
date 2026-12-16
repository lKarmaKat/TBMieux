package dev.karmakat.tbmieux.data.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.LocationProvider
import dev.karmakat.tbmieux.domain.LocationResult
import dev.karmakat.tbmieux.domain.UserFix
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Position ponctuelle via `android.location.LocationManager` (aucun Google Play Services) : une seule demande
 * (`getCurrentLocation`), jamais de mises à jour continues, rien en arrière-plan, rien de conservé.
 *
 * Fournisseurs essayés dans l'ordre : fusionné du système, réseau, puis GPS (seulement si la permission de précision fine est
 * accordée). Le temps total est borné par [timeoutMillis] (réparti entre les fournisseurs) ; l'annulation de la coroutine annule
 * la demande en cours. L'appel se fait hors du thread principal.
 */
class AndroidLocationProvider(
    private val context: Context,
    private val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : LocationProvider {

    override suspend fun currentLocation(): LocationResult = withContext(dispatcher) {
        val manager = context.getSystemService(LocationManager::class.java) ?: return@withContext LocationResult.Unavailable
        try {
            if (!manager.isLocationEnabled) return@withContext LocationResult.Disabled
            val candidates = candidates(manager)
            if (candidates.isEmpty()) return@withContext LocationResult.Unavailable
            val slice = timeoutMillis / candidates.size
            for (provider in candidates) {
                val location = withTimeoutOrNull(slice) { current(manager, provider) }
                if (location != null) return@withContext LocationResult.Found(location.toFix())
            }
            LocationResult.Unavailable
        } catch (e: SecurityException) {
            LocationResult.PermissionDenied
        } catch (e: IllegalArgumentException) {
            // Fournisseur inconnu de cet appareil.
            LocationResult.Unavailable
        }
    }

    private fun candidates(manager: LocationManager): List<String> {
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) throw SecurityException("Aucune permission de position")
        val wanted = buildList {
            add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            if (fine) add(LocationManager.GPS_PROVIDER)
        }
        return wanted.filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
    }

    private suspend fun current(manager: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            try {
                // Exécuteur direct : le rappel ne fait que reprendre la coroutine.
                manager.getCurrentLocation(provider, signal, { it.run() }) { location -> continuation.resume(location) }
            } catch (e: SecurityException) {
                if (continuation.isActive) continuation.resumeWith(Result.failure(e))
            }
        }

    private fun Location.toFix() = UserFix(GeoPoint(latitude, longitude), if (hasAccuracy()) accuracy else null)

    companion object {
        const val DEFAULT_TIMEOUT_MILLIS = 20_000L
    }
}
