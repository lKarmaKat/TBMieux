package dev.karmakat.tbmieux.testutil

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.robolectric.shadows.ShadowLooper

/**
 * Attribue au test fautif une exception de coroutine non capturée (typiquement dans le `viewModelScope` d'une activité détruite).
 *
 * Sans cette règle, `kotlinx-coroutines-test` garde ces exceptions et les rapporte au PROCHAIN `runTest` du même processus
 * (`UncaughtExceptionsBeforeTest`) : un test innocent échoue à la place du fautif. La règle vide le looper principal une fois le test
 * (et ses `@After`) terminé, puis lance un `runTest {}` vide, qui relance ce qui a été retenu : l'échec tombe dans le bon test.
 * Au début de chaque test, la règle vide aussi les exceptions héritées d'un test précédent (autre classe, hors règle) : elles sont
 * écartées pour que l'attribution reste exacte ; l'échec du test lui-même n'est jamais masqué (voir `evaluate`).
 *
 * Limites : une exception levée avant tout `runTest` va au handler du thread, que la règle ne voit pas ; si `idleMainLooper` lève,
 * le `runTest` final est sauté.
 *
 * À déclarer avec `@get:Rule(order = 0)` (rule la plus externe : la règle de composition doit être d'`order = 1`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UncaughtLeakRule : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            var failure: Throwable? = null
            // Exceptions héritées d'un test précédent : ce test n'en est pas responsable.
            try {
                runTest { }
            } catch (_: Throwable) {
            }
            try {
                base.evaluate()
            } catch (t: Throwable) {
                failure = t
            }
            try {
                ShadowLooper.idleMainLooper()
                runTest { }
            } catch (t: Throwable) {
                if (failure != null) failure.addSuppressed(t)
                else failure = IllegalStateException("fuite de coroutine pendant ce test : ${t.message}", t)
            }
            failure?.let { throw it }
        }
    }
}
