package dev.karmakat.tbmieux.testutil

import android.app.Application
import dev.karmakat.tbmieux.domain.AlertCache
import dev.karmakat.tbmieux.domain.DepartureCache
import dev.karmakat.tbmieux.domain.FavoriteRepository
import dev.karmakat.tbmieux.domain.RefreshAlerts
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.domain.WidgetConfigRepository
import dev.karmakat.tbmieux.widget.BatteryBannerPreferences
import dev.karmakat.tbmieux.widget.BatteryOptimizationStatus
import dev.karmakat.tbmieux.widget.InMemoryPendingWidgetPin
import dev.karmakat.tbmieux.widget.LiveWidgetIds
import dev.karmakat.tbmieux.widget.PendingWidgetPin
import dev.karmakat.tbmieux.widget.WidgetDependencies
import dev.karmakat.tbmieux.widget.WidgetDependenciesProvider
import dev.karmakat.tbmieux.widget.WidgetClickInfo
import dev.karmakat.tbmieux.widget.WidgetClickOutcome
import dev.karmakat.tbmieux.widget.WidgetRefreshState
import dev.karmakat.tbmieux.widget.WidgetRunInfo
import dev.karmakat.tbmieux.widget.WidgetUpdater
import dev.karmakat.tbmieux.work.WidgetRefresher
import dev.karmakat.tbmieux.work.WidgetWorkScheduler
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Configuration des widgets en mémoire, avec la sémantique du DAO (doublons écartés, orphelins purgés). */
class FakeWidgetConfigRepository(private val existingFavorites: () -> Set<Long> = { emptySet() }) : WidgetConfigRepository {
    private val state = MutableStateFlow<Map<Int, List<Long>>>(emptyMap())
    val current: Map<Int, List<Long>> get() = state.value
    var setError: Exception? = null
    var allError: Exception? = null
    val purges = mutableListOf<Collection<Int>>()

    /** Pose directement une configuration (sans contrôle d'existence des favoris). */
    fun put(appWidgetId: Int, favoriteIds: List<Long>) {
        state.value = state.value + (appWidgetId to favoriteIds)
    }

    override suspend fun favoriteIds(appWidgetId: Int): List<Long> = state.value[appWidgetId].orEmpty()

    override fun observe(appWidgetId: Int): Flow<List<Long>> = state.map { it[appWidgetId].orEmpty() }

    override suspend fun setFavorites(appWidgetId: Int, favoriteIds: List<Long>): List<Long> {
        setError?.let { throw it }
        val existing = existingFavorites()
        val kept = favoriteIds.distinct().filter { it in existing }
        state.value = if (kept.isEmpty()) state.value - appWidgetId else state.value + (appWidgetId to kept)
        return kept
    }

    override suspend fun delete(appWidgetId: Int) {
        state.value = state.value - appWidgetId
    }

    override suspend fun configuredWidgetIds(): List<Int> = state.value.filterValues { it.isNotEmpty() }.keys.sorted()

    override fun observeConfiguredWidgetIds(): Flow<List<Int>> = state.map { m -> m.filterValues { it.isNotEmpty() }.keys.sorted() }

    override suspend fun all(): Map<Int, List<Long>> {
        allError?.let { throw it }
        return state.value
    }

    override suspend fun purgeOrphans(liveWidgetIds: Collection<Int>): Int {
        purges += liveWidgetIds
        val existing = existingFavorites()
        val before = state.value.values.sumOf { it.size }
        state.value = state.value.filterKeys { it in liveWidgetIds }.mapValues { (_, ids) -> ids.filter { it in existing } }.filterValues { it.isNotEmpty() }
        return before - state.value.values.sumOf { it.size }
    }
}

class FakeWidgetRefreshState : WidgetRefreshState {
    var started: Instant? = null
    override suspend fun startedAt(): Instant? = started
    override suspend fun markStarted(at: Instant) {
        started = at
    }

    override suspend fun clear() {
        started = null
    }

    var run: WidgetRunInfo? = null
    override suspend fun recordRun(run: WidgetRunInfo) {
        this.run = run
    }

    override suspend fun lastRun(): WidgetRunInfo? = run

    var click: WidgetClickInfo? = null
    var beforeClickOutcome: () -> Unit = {}
    override suspend fun recordClick(click: WidgetClickInfo) {
        if (click.outcome != WidgetClickOutcome.RECEIVED) beforeClickOutcome()
        this.click = click
    }

    override suspend fun lastClick(): WidgetClickInfo? = click

    var failed = false
    override suspend fun lastRefreshFailed(): Boolean = failed
    override suspend fun markRefreshFailed(failed: Boolean) {
        this.failed = failed
    }
}

/** Planificateur qui journalise les demandes (aucun WorkManager). */
class RecordingWidgetScheduler : WidgetWorkScheduler {
    val calls = mutableListOf<String>()
    var redrawDelay: Duration? = null
    fun count(name: String) = calls.count { it == name }

    override fun ensurePeriodic() {
        calls += "ensurePeriodic"
    }

    override fun cancelAll() {
        calls += "cancelAll"
    }

    override fun refreshSoon() {
        calls += "refreshSoon"
    }

    var redrawRefresh = false

    override fun scheduleRedraw(delay: Duration, refresh: Boolean) {
        calls += "scheduleRedraw"
        redrawDelay = delay
        redrawRefresh = refresh
    }

    override fun cancelRedraw() {
        calls += "cancelRedraw"
        redrawDelay = null
    }
}

class RecordingWidgetUpdater : WidgetUpdater {
    var count = 0
    var error: Exception? = null
    override suspend fun updateAll() {
        count++
        error?.let { throw it }
    }
}

/** Dépendances des widgets entièrement en mémoire (aucun réseau, aucune base). */
class TestWidgetDependencies(
    override val clock: Clock = TestClock(),
    override val favoriteRepository: FakeFavoriteRepository = FakeFavoriteRepository(),
    override val departureCache: FakeDepartureCache = FakeDepartureCache(),
    val departureSource: FakeDepartureSource = FakeDepartureSource(),
    override val alertCache: FakeAlertCache = FakeAlertCache(),
    val alertSource: FakeAlertSource = FakeAlertSource(),
    var live: Set<Int> = setOf(1),
    override val widgetScheduler: WidgetWorkScheduler = RecordingWidgetScheduler(),
    /** Widget des trajets (S9b) ; `null` pour les tests du seul widget des favoris. */
    override val tripWidget: dev.karmakat.tbmieux.widget.TripWidgetDependencies? = null,
    forcedBudget: Duration = WidgetRefresher.FORCED_BUDGET,
) : WidgetDependencies {
    override val widgetConfig = FakeWidgetConfigRepository { favoriteRepository.current.map { it.id }.toSet() }
    override val pendingWidgetPin: PendingWidgetPin = InMemoryPendingWidgetPin()
    override val widgetRefreshState = FakeWidgetRefreshState()
    override val widgetUpdater = RecordingWidgetUpdater()
    override val liveWidgetIds = LiveWidgetIds { live }
    override val refreshDepartures: RefreshDepartures = RefreshDepartures(departureSource, departureCache, favoriteRepository, clock)
    override val refreshAlerts: RefreshAlerts = RefreshAlerts(alertSource, alertCache, clock)
    /** Messages de journal du rafraîchisseur (jamais `Log` : absent des tests JVM purs). */
    val logs = mutableListOf<String>()
    override val widgetRefresher: WidgetRefresher = WidgetRefresher(this, log = { message, _ -> logs += message }, forcedBudget = forcedBudget)
    /** Portée de test des redessins différés (temps virtuel : avancée explicite). */
    val backgroundTestScope = kotlinx.coroutines.test.TestScope()
    override val backgroundScope: kotlinx.coroutines.CoroutineScope get() = backgroundTestScope
    val scheduler: RecordingWidgetScheduler get() = widgetScheduler as RecordingWidgetScheduler
}

class FakeBatteryStatus(var exempt: Boolean = false) : BatteryOptimizationStatus {
    override fun isIgnoringBatteryOptimizations(): Boolean = exempt
}

class FakeBatteryBannerPreferences(initial: Boolean = false) : BatteryBannerPreferences {
    private val state = MutableStateFlow(initial)
    override val dismissed: Flow<Boolean> = state
    override suspend fun setDismissed() {
        state.value = true
    }

    override suspend fun clearDismissed() {
        state.value = false
    }
}

/** Application de test qui fournit les dépendances des widgets (à poser dans `deps` avant utilisation). */
class WidgetTestApplication : Application(), WidgetDependenciesProvider {
    lateinit var deps: WidgetDependencies
    override val widgetDependencies: WidgetDependencies get() = deps
}

/** Dépendances du widget des trajets en mémoire : dépôt de trajets factice, sources de passages et d'horaires factices. */
class TestTripWidgetDependencies(
    clock: Clock,
    val repository: dev.karmakat.tbmieux.ui.trips.FakeTripRepository = dev.karmakat.tbmieux.ui.trips.FakeTripRepository(),
    val sources: FakeTripSources = TripScenario.sources(),
    var live: Set<Int> = setOf(11),
) : dev.karmakat.tbmieux.widget.TripWidgetDependencies {
    override val tripRepository: dev.karmakat.tbmieux.domain.TripRepository get() = repository
    override val results = dev.karmakat.tbmieux.domain.TripResultsStore()
    override val liveTripWidgetIds = LiveWidgetIds { live }
    val computeUseCase = dev.karmakat.tbmieux.domain.ComputeTripResults(sources, sources, clock)
    var computeCalls = 0
    override suspend fun compute(trips: List<dev.karmakat.tbmieux.domain.Trip>): List<dev.karmakat.tbmieux.domain.TripResult> {
        computeCalls++
        return computeUseCase(trips)
    }
}
