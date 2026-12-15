package dev.karmakat.tbmieux.domain

import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.ui.trips.FakeTripRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConvertFavoritesToTripsTest {
    private class MemoryState : FavoriteConversionState {
        var done = false
        override suspend fun isDone() = done
        override suspend fun markDone() { done = true }
    }

    private val favorites = FakeFavoriteRepository()
    private val trips = FakeTripRepository()
    private val state = MemoryState()
    private fun converter() = ConvertFavoritesToTrips(favorites, trips, state) { "Ligne ${it.lineCode} · ${it.stopName}" }

    private fun fav(line: String, stop: String, dir: String = "0") =
        NewFavorite("bordeaux:StopPoint:$stop", "bordeaux:Line:$line:LOC", dir, "Arrêt $stop", line, "Vers $dir")

    @Test
    fun `chaque favori devient un trajet a une etape sans descente et sans plage dans l'ordre des favoris`() = runBlocking {
        favorites.add(fav("1", "10"))
        favorites.add(fav("A", "20", "1"))
        assertEquals(2, converter()())
        val list = trips.trips.first()
        assertEquals(listOf("Ligne 1 · Arrêt 10", "Ligne A · Arrêt 20"), list.map { it.name })
        val trip = list[0]
        assertNull(trip.range)
        assertTrue(isActive(trip, java.time.Instant.parse("2026-12-15T03:00:00Z")))
        val step = trip.itineraries.single().steps.single()
        assertEquals("bordeaux:Line:1:LOC", step.lineRef)
        assertEquals("bordeaux:StopPoint:10", step.boardStopRef)
        assertEquals("0", step.directionRef)
        assertFalse(step.hasAlight)
        assertTrue(state.done)
    }

    @Test
    fun `les favoris ne sont ni modifies ni supprimes`() = runBlocking {
        favorites.add(fav("1", "10"))
        val before = favorites.favorites.first()
        converter()()
        assertEquals(before, favorites.favorites.first())
    }

    @Test
    fun `idempotente - un second passage ne cree rien et un trajet supprime ne revient pas`() = runBlocking {
        favorites.add(fav("1", "10"))
        assertEquals(1, converter()())
        assertEquals(0, converter()())
        trips.delete(trips.trips.first().single().id)
        assertEquals(0, converter()())
        assertTrue(trips.trips.first().isEmpty())
    }

    @Test
    fun `reprise apres interruption - un favori deja converti n'est pas double`() = runBlocking {
        favorites.add(fav("1", "10"))
        favorites.add(fav("A", "20"))
        converter()()
        state.done = false // le drapeau n'avait pas pu etre ecrit
        assertEquals(0, converter()())
        assertEquals(2, trips.trips.first().size)
    }

    @Test
    fun `un echec de sauvegarde ne bloque pas les autres et n'ecrit pas le drapeau`() = runBlocking {
        favorites.add(fav("1", "10"))
        trips.failSave = true
        assertEquals(0, converter()())
        assertFalse(state.done)
        trips.failSave = false
        assertEquals(1, converter()())
        assertTrue(state.done)
    }

    @Test
    fun `sans favori - rien a faire et drapeau pose`() = runBlocking {
        assertEquals(0, converter()())
        assertTrue(state.done)
    }

    @Test
    fun `les trajets existants sont conserves et les convertis viennent a la suite`() = runBlocking {
        trips.save(Trip(0, "Existant", 0, listOf(Itinerary(listOf(Step("L", "1", "X", "x", "0", "d", "Y", "y")))), ActivationRange.morning()))
        favorites.add(fav("1", "10"))
        converter()()
        assertEquals(listOf("Existant", "Ligne 1 · Arrêt 10"), trips.trips.first().map { it.name })
    }
}
