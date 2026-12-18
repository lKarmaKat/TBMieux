package dev.karmakat.tbmieux.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.ReferentielDownloadState
import dev.karmakat.tbmieux.domain.ReferentielInfoSource
import dev.karmakat.tbmieux.widget.BatteryBannerPreferences
import dev.karmakat.tbmieux.widget.BatteryOptimizationStatus
import dev.karmakat.tbmieux.widget.WidgetClickInfo
import dev.karmakat.tbmieux.widget.WidgetRunInfo
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val lineCount: Int = 0,
    val stopPointCount: Int = 0,
    /** `null` : aucune mise à jour réussie à ce jour. */
    val referentielUpdated: Instant? = null,
    val download: ReferentielDownloadState = ReferentielDownloadState.Unknown,
    /** Exemption d'optimisation de batterie accordée à l'application. */
    val batteryExempt: Boolean = true,
    /** L'utilisateur a masqué le bandeau d'aide de E1 (révocable ici). */
    val bannerDismissed: Boolean = false,
    /** Dernière actualisation des widgets (diagnostic) ; `null` : aucune depuis l'installation. */
    val widgetRun: WidgetRunInfo? = null,
    val widgetClick: WidgetClickInfo? = null,
    /** Délai (secondes) de l'actualisation à l'écran ; 0 = désactivée. */
    val liveRefreshSeconds: Int = DEFAULT_LIVE_REFRESH_SECONDS,
) {
    /** Une mise à jour est déjà demandée ou en cours : le bouton est désactivé (pas de doublon). */
    val updating: Boolean
        get() = download == ReferentielDownloadState.Downloading || download == ReferentielDownloadState.WaitingForNetwork
}

/**
 * Écran E5 « Réglages » : date de mise à jour du référentiel et mise à jour immédiate, aide Xiaomi / batterie (avec
 * révocation du masquage du bandeau de E1), information sur l'actualisation des widgets, « À propos ».
 *
 * @param requestUpdate demande une mise à jour immédiate des référentiels (production : `ReferentielScheduler`).
 */
class SettingsViewModel(
    referentiel: ReferentielInfoSource,
    private val batteryStatus: BatteryOptimizationStatus,
    private val bannerPreferences: BatteryBannerPreferences,
    private val liveRefreshPreferences: LiveRefreshPreferences = NoLiveRefreshPreferences,
    private val requestUpdate: () -> Unit,
    downloadState: Flow<ReferentielDownloadState> = flowOf(ReferentielDownloadState.Unknown),
    private val lastWidgetRun: suspend () -> WidgetRunInfo? = { null },
    private val lastWidgetClick: suspend () -> WidgetClickInfo? = { null },
) : ViewModel() {

    private val widgetRun = MutableStateFlow<WidgetRunInfo?>(null)
    private val widgetClick = MutableStateFlow<WidgetClickInfo?>(null)

    private val exempt = MutableStateFlow(batteryStatus.isIgnoringBatteryOptimizations())

    private val referentielInfo = combine(referentiel.lineCount, referentiel.stopPointCount, referentiel.lastUpdated) { lines, stops, updated ->
        Triple(lines, stops, updated)
    }

    val uiState: StateFlow<SettingsUiState> = combine(referentielInfo, downloadState, exempt, bannerPreferences.dismissed, combine(widgetRun, widgetClick, liveRefreshPreferences.seconds) { r, c, l -> Triple(r, c, l) }) { (lines, stops, updated), download, exempt, dismissed, (run, click, liveSeconds) ->
        SettingsUiState(
            lineCount = lines,
            stopPointCount = stops,
            referentielUpdated = updated,
            download = download,
            batteryExempt = exempt,
            bannerDismissed = dismissed,
            widgetRun = run,
            widgetClick = click,
            liveRefreshSeconds = liveSeconds,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    /** « Mettre à jour maintenant » : ignoré tant qu'une mise à jour est déjà en cours ou en attente de connexion. */
    fun updateNow() {
        if (uiState.value.updating) return
        requestUpdate()
    }

    /** Relit l'exemption de batterie (retour des réglages système) et le diagnostic des widgets. */
    fun refreshBatteryStatus() {
        exempt.value = batteryStatus.isIgnoringBatteryOptimizations()
        viewModelScope.launch {
            try {
                widgetRun.value = lastWidgetRun()
                widgetClick.value = lastWidgetClick()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    /** Mémorise le délai de l'actualisation à l'écran (pris en compte à la prochaine ouverture de E1 ou E3). */
    fun setLiveRefreshSeconds(seconds: Int) {
        viewModelScope.launch {
            try {
                liveRefreshPreferences.setSeconds(seconds)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Stockage indisponible : le choix précédent reste affiché.
            }
        }
    }

    /** Révoque le masquage du bandeau d'aide de E1. */
    fun restoreBanner() {
        viewModelScope.launch {
            try {
                bannerPreferences.clearDismissed()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Stockage indisponible : le bouton reste affiché, l'utilisateur peut réessayer.
            }
        }
    }
}
