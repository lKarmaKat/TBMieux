package dev.karmakat.tbmieux.app

import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.data.repository.GtfsRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Câblage du démarrage : base GTFS vide et aucun réseau, l'extrait embarqué est importé hors du thread principal. */
@RunWith(RobolectricTestRunner::class)
class StartupGtfsTest {

    @Test
    fun `au demarrage sans reseau l'extrait GTFS embarque est importe`() {
        val app = ApplicationProvider.getApplicationContext<TbmieuxApplication>()
        val repo = app.container.gtfsRepository
        // Le démarrage (coroutine sur IO) importe l'extrait : on attend, sans jamais bloquer le thread principal plus de quelques secondes.
        val deadline = System.nanoTime() + 90_000_000_000L
        // L'origine est écrite après les données : on attend les deux.
        while (runBlocking { repo.isEmpty() || repo.source() == null } && System.nanoTime() < deadline) Thread.sleep(50)
        assertFalse("l'extrait embarqué doit être importé au démarrage", runBlocking { repo.isEmpty() })
        assertEquals(GtfsRepository.SOURCE_EMBEDDED, runBlocking { repo.source() })
        // Le téléchargement reste dû (jamais tenté) : la planification immédiate est demandée.
        assertTrue(runBlocking { app.container.prepareGtfs() })
    }
}
