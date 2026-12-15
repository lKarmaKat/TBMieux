package dev.karmakat.tbmieux.domain

import dev.karmakat.tbmieux.testutil.FakeAlertCache
import dev.karmakat.tbmieux.testutil.FakeAlertSource
import dev.karmakat.tbmieux.testutil.TestClock
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AlertRefreshLauncherTest {
    private val clock = TestClock()
    private val cache = FakeAlertCache()
    private val source = FakeAlertSource()
    private val launcher = AlertRefreshLauncher(RefreshAlerts(source, cache, clock))

    @Test
    fun `une rafale d'appels pendant une actualisation n'emet qu'une requete`() = runTest {
        val release = CompletableDeferred<Unit>()
        source.beforeAnswer = { release.await() }
        repeat(5) { launcher.launch(this, force = true) }
        runCurrent()
        release.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, source.calls)
    }

    @Test
    fun `apres la fin d'une actualisation une nouvelle est possible`() = runTest {
        launcher.launch(this, force = false)
        advanceUntilIdle()
        clock.advance(Duration.ofMinutes(6))
        launcher.launch(this, force = false)
        advanceUntilIdle()
        assertEquals(2, source.calls)
    }

    @Test
    fun `un echec ou une erreur imprevue ne remonte jamais et libere le lanceur`() = runTest {
        source.error = IllegalStateException("boum")
        launcher.launch(this, force = true)
        advanceUntilIdle()
        clock.advance(Duration.ofMinutes(1))
        source.error = IOException("coupure")
        launcher.launch(this, force = true)
        advanceUntilIdle()
        assertEquals(2, source.calls)
    }
}
