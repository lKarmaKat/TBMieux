package dev.karmakat.tbmieux.app

import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.testutil.HermeticApplication
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Garde-fou S7 : aucun test ne doit atteindre l'API TBM réelle.
 *
 * 1. Analyse statique des sources de test : seul `HermeticApplication` construit un [dev.karmakat.tbmieux.AppContainer] ;
 *    toute API Retrofit de test pointe vers un serveur local (`server.url(...)`) ; aucune URL de production n'est citée.
 * 2. Exécution : le conteneur de l'application de test (utilisé par `MainActivity`, les workers, les widgets) échoue localement
 *    pour chaque dépôt qui appelle le réseau.
 */
@RunWith(RobolectricTestRunner::class)
class NoRealNetworkGuardTest {

    private val testSources: List<File> by lazy {
        val root = listOf(File("src/test/java"), File("app/src/test/java")).firstOrNull { it.isDirectory }
            ?: fail("sources de test introuvables depuis ${File(".").absolutePath}").let { error("unreachable") }
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    private fun offenders(predicate: (File, String) -> Boolean): List<String> =
        testSources.filter { it.name != "NoRealNetworkGuardTest.kt" }
            .filter { predicate(it, it.readText()) }
            .map { it.name }

    @Test
    fun `les sources de test ne citent aucune URL de production`() {
        assertEquals(emptyList<String>(), offenders { _, text -> "mecatran.com" in text || "TBM_BASE_URL" in text })
    }

    @Test
    fun `seule l'application de test construit le vrai conteneur`() {
        assertEquals(emptyList<String>(), offenders { file, text -> file.name != "HermeticApplication.kt" && "AppContainer(" in text })
    }

    @Test
    fun `toute API de test est creee sur un serveur local`() {
        assertTrue("l'analyse doit voir les sources de test", testSources.size > 20)
        val total = testSources.sumOf { Regex("""create(VehiclePositions)?Api\(""").findAll(it.readText()).count() }
        assertTrue("l'analyse doit voir les appels createApi existants", total >= 3)
        val withoutLocalServer = testSources.filter { it.name != "NoRealNetworkGuardTest.kt" }.flatMap { file ->
            // `createApi(client, server.url(...))` : le second argument est obligatoire (sinon l'URL de production par défaut).
            Regex("""create(?:VehiclePositions)?Api\(([^)]*(\([^)]*\))?[^)]*)\)""").findAll(file.readText())
                .filter { "server.url(" !in it.value }
                .map { "${file.name}: ${it.value}" }
                .toList()
        }
        assertEquals(emptyList<String>(), withoutLocalServer)
    }

    @Test
    fun `aucun client HTTP de test ne sort sur le reseau en dehors du serveur local`() {
        val raw = offenders { file, text ->
            // DemoApiInterceptorTest : client dont le dernier intercepteur lève une exception, aucune connexion possible.
            file.name != "HermeticApplication.kt" && file.name != "DemoApiInterceptorTest.kt" &&
                (Regex("""\bOkHttpClient\s*\(""").containsMatchIn(text) || "OkHttpClient.Builder()" in text || "HttpURLConnection" in text || "java.net.URL(" in text)
        }
        assertEquals(emptyList<String>(), raw)
    }

    @Test
    fun `robolectric utilise l'application hermetique`() {
        val properties = listOf(File("src/test/resources/robolectric.properties"), File("app/src/test/resources/robolectric.properties"))
            .first { it.isFile }.readText()
        assertTrue(properties.contains("application=dev.karmakat.tbmieux.testutil.HermeticApplication"))
        assertTrue(ApplicationProvider.getApplicationContext<TbmieuxApplication>() is HermeticApplication)
    }

    @Test
    fun `chaque depot du conteneur de test echoue localement sans atteindre le reseau`() {
        val container = ApplicationProvider.getApplicationContext<TbmieuxApplication>().container
        val before = HermeticApplication.blockedRequests.get()
        val calls: List<suspend () -> Unit> = listOf(
            { container.referentielRepository.refresh() },
            { container.departureRepository.fetchDepartures("bordeaux:StopPoint:BP:279:LOC", "bordeaux:Line:01:LOC") },
            { container.alertRepository.fetchAlerts() },
        )
        calls.forEach { call ->
            try {
                runBlocking { call() }
                fail("aucun appel réseau ne doit aboutir")
            } catch (e: java.io.IOException) {
                assertTrue(e.message.orEmpty().contains("Hors ligne"))
            } catch (e: dev.karmakat.tbmieux.data.api.TbmApiException) {
                // Erreur de transport classée par la couche API : la cause est le blocage local.
                assertTrue(generateSequence<Throwable>(e) { it.cause }.any { it.message.orEmpty().contains("Hors ligne") })
            }
        }
        assertTrue(HermeticApplication.blockedRequests.get() >= before + calls.size)
        // Les positions des bus signalent leur échec au lieu de le lever.
        val beforeVehicles = HermeticApplication.blockedRequests.get()
        assertTrue(runBlocking { container.vehiclePositions.current() }.lastFailed)
        assertTrue(HermeticApplication.blockedRequests.get() > beforeVehicles)
    }
}
