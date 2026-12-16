package dev.karmakat.tbmieux.domain

import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.at
import dev.karmakat.tbmieux.testutil.boarding
import dev.karmakat.tbmieux.testutil.jc
import dev.karmakat.tbmieux.testutil.journey
import dev.karmakat.tbmieux.testutil.step
import dev.karmakat.tbmieux.testutil.timetable
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ComputeTripResultsTest {

    private val l1 = "L1"
    private val l2 = "L2"
    private val clock = TestClock(at("08:00"))

    private val tt1 = timetable(
        l1, "0",
        journey("j1", l1, "0", jc("A", at("08:10")), jc("C", at("08:25"))),
        journey("j2", l1, "0", jc("A", at("08:30")), jc("C", at("08:45"))),
    )
    private val tt2 = timetable(
        l2, "0",
        journey("k1", l2, "0", jc("C", at("08:30")), jc("E", at("08:45"))),
        journey("k2", l2, "0", jc("C", at("08:50")), jc("E", at("09:05"))),
    )

    private class FakeDepartures(val byStop: Map<String, List<Departure>>) : DepartureSource {
        val calls = mutableListOf<Pair<String, String?>>()
        var failWith: Exception? = null
        val inFlight = AtomicInteger()
        val maxInFlight = AtomicInteger()
        var delayMs = 0L

        override suspend fun fetch(stopPointRef: String, lineRef: String?): DepartureBatch {
            calls += stopPointRef to lineRef
            val n = inFlight.incrementAndGet()
            maxInFlight.updateAndGet { maxOf(it, n) }
            try {
                if (delayMs > 0) delay(delayMs)
                failWith?.let { throw it }
                return DepartureBatch(stopPointRef, null, byStop[stopPointRef].orEmpty())
            } finally {
                inFlight.decrementAndGet()
            }
        }
    }

    private class FakeTimetables(val all: List<EstimatedTimetable>) : TimetableSource {
        val calls = mutableListOf<Pair<String, String>>()
        val failing = mutableSetOf<String>()
        val inFlight = AtomicInteger()
        val maxInFlight = AtomicInteger()
        var delayMs = 0L
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun timetable(lineRef: String, directionRef: String): EstimatedTimetable {
            calls += lineRef to directionRef
            val n = inFlight.incrementAndGet()
            maxInFlight.updateAndGet { maxOf(it, n) }
            try {
                gate?.await()
                if (delayMs > 0) delay(delayMs)
                if (lineRef in failing) throw TimetableFetchException(RefreshFailure.Network, "hors ligne")
                return all.first { it.lineRef == lineRef && it.directionRef == directionRef }
            } finally {
                inFlight.decrementAndGet()
            }
        }
    }

    private val stepA = step(l1, "A", "0", "C")
    private val stepC = step(l2, "C", "0", "E")

    private fun trip(id: Long, vararg itineraries: Itinerary) = Trip(id, "T$id", id.toInt(), itineraries.toList(), null)

    private val deps = mapOf(
        "A" to listOf(boarding(l1, "0", "j1", at("08:10")), boarding(l1, "0", "j2", at("08:30"))),
    )

    private fun useCase(d: FakeDepartures, t: FakeTimetables, max: Int = 3) = ComputeTripResults(d, t, clock, max)

    @Test
    fun `un trajet a deux etapes - resultat par itineraire et plus rapide`() = runTest {
        val d = FakeDepartures(deps)
        val t = FakeTimetables(listOf(tt1, tt2))
        val result = useCase(d, t)(trip(1, Itinerary(listOf(stepA, stepC)), Itinerary(listOf(stepA))))
        assertEquals(2, result.itineraries.size)
        assertEquals(at("08:45"), result.itineraries[0].firstComplete!!.arrivalAt) // 08:25 + marge -> k1 08:30 -> 08:45
        assertEquals(at("08:25"), result.itineraries[1].firstComplete!!.arrivalAt)
        assertEquals(1, result.fastestIndex)
        assertEquals(at("08:00"), result.computedAt)
    }

    @Test
    fun `le calcul pur passe par le dispatcher injecte`() = runTest {
        val dispatches = AtomicInteger()
        val counting = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                dispatches.incrementAndGet()
                block.run()
            }
        }
        val d = FakeDepartures(deps)
        val t = FakeTimetables(listOf(tt1, tt2))
        val result = ComputeTripResults(d, t, clock, computeDispatcher = counting)(trip(1, Itinerary(listOf(stepA, stepC))))
        assertEquals(1, result.itineraries.size)
        assertTrue("le calcul doit etre redirige vers le dispatcher", dispatches.get() > 0)
    }

    @Test
    fun `mutualisation - un appel par arret et par couple ligne et sens entre trajets et itineraires`() = runTest {
        val d = FakeDepartures(deps)
        val t = FakeTimetables(listOf(tt1, tt2))
        val results = useCase(d, t)(
            listOf(
                trip(1, Itinerary(listOf(stepA, stepC)), Itinerary(listOf(stepA))),
                trip(2, Itinerary(listOf(stepA, stepC))),
            ),
        )
        assertEquals(2, results.size)
        assertEquals(1, d.calls.size)
        assertEquals("A" to l1, d.calls.single()) // une seule ligne attendue à l'arrêt : LineRef transmis
        assertEquals(setOf(l1 to "0", l2 to "0"), t.calls.toSet())
        assertEquals(2, t.calls.size)
    }

    @Test
    fun `plusieurs lignes au meme arret de montee - pas de filtre LineRef`() = runTest {
        val d = FakeDepartures(deps)
        val t = FakeTimetables(listOf(tt1, tt2))
        useCase(d, t)(trip(1, Itinerary(listOf(stepA)), Itinerary(listOf(step("L9", "A", "0", "Z")))))
        assertEquals(listOf("A" to null), d.calls)
    }

    @Test
    fun `aucun passage - aucun appel d'horaire`() = runTest {
        val d = FakeDepartures(emptyMap())
        val t = FakeTimetables(listOf(tt1, tt2))
        val result = useCase(d, t)(trip(1, Itinerary(listOf(stepA, stepC))))
        assertTrue(t.calls.isEmpty())
        assertTrue(result.itineraries.single().hasNoDeparture)
        assertNull(result.fastestIndex)
        assertNull(result.itineraries.single().dataFailure)
    }

    @Test
    fun `passages deja partis ecartes`() = runTest {
        clock.now = at("08:20")
        val d = FakeDepartures(deps)
        val t = FakeTimetables(listOf(tt1))
        val result = useCase(d, t)(trip(1, Itinerary(listOf(stepA))))
        assertEquals(listOf(at("08:30")), result.itineraries.single().chains.map { it.departureAt })
    }

    @Test
    fun `echec de stop-monitoring - isole et classe`() = runTest {
        val d = FakeDepartures(deps).also { it.failWith = DepartureFetchException(RefreshFailure.Network, "x") }
        val t = FakeTimetables(listOf(tt1))
        val result = useCase(d, t)(trip(1, Itinerary(listOf(stepA))))
        assertEquals(RefreshFailure.Network, result.itineraries.single().dataFailure)
        assertTrue(result.itineraries.single().chains.isEmpty())
        assertTrue(t.calls.isEmpty())
    }

    @Test
    fun `echec d'un horaire - seul l'itineraire concerne est touche`() = runTest {
        val d = FakeDepartures(deps)
        val t = FakeTimetables(listOf(tt1, tt2)).also { it.failing += l2 }
        val result = useCase(d, t)(trip(1, Itinerary(listOf(stepA, stepC)), Itinerary(listOf(stepA))))
        val failed = result.itineraries[0].chains.first() as ChainOutcome.Failed
        assertEquals(ChainFailure.TimetableUnavailable, failed.reason)
        assertEquals(1, failed.stepIndex)
        assertEquals(at("08:25"), result.itineraries[1].firstComplete!!.arrivalAt)
        assertEquals(1, result.fastestIndex)
    }

    @Test
    fun `trajet sans etape ou sans itineraire - pas d'exception`() = runTest {
        val d = FakeDepartures(deps)
        val t = FakeTimetables(listOf(tt1))
        val result = useCase(d, t)(listOf(trip(1), trip(2, Itinerary(emptyList()))))
        assertTrue(result[0].itineraries.isEmpty())
        assertTrue(result[1].itineraries.single().hasNoDeparture)
        assertTrue(d.calls.isEmpty())
    }

    @Test
    fun `au plus 3 requetes en parallele`() = runTest {
        val stops = ('A'..'H').map { it.toString() }
        val d = FakeDepartures(stops.associateWith { listOf(boarding(l1, "0", "j1", at("08:10"))) }).also { it.delayMs = 100 }
        val t = FakeTimetables(listOf(tt1)).also { it.delayMs = 100 }
        val trips = stops.mapIndexed { i, s -> trip(i + 1L, Itinerary(listOf(step(l1, s, "0", "C")))) }
        useCase(d, t)(trips)
        assertEquals(8, d.calls.size)
        assertTrue("stop-monitoring : ${d.maxInFlight.get()}", d.maxInFlight.get() <= 3)
        assertTrue(d.maxInFlight.get() >= 2)
        assertTrue(t.maxInFlight.get() <= 3)
    }

    @Test
    fun `plafond partage entre appels simultanes`() = runTest {
        val stops = ('A'..'F').map { it.toString() }
        val d = FakeDepartures(stops.associateWith { listOf(boarding(l1, "0", "j1", at("08:10"))) }).also { it.delayMs = 100 }
        val t = FakeTimetables(listOf(tt1))
        val uc = useCase(d, t)
        val a = async { uc(stops.take(3).mapIndexed { i, s -> trip(i + 1L, Itinerary(listOf(step(l1, s, "0", "C")))) }) }
        val b = async { uc(stops.drop(3).mapIndexed { i, s -> trip(i + 10L, Itinerary(listOf(step(l1, s, "0", "C")))) }) }
        a.await(); b.await()
        assertTrue(d.maxInFlight.get() <= 3)
    }

    @Test
    fun `l'annulation n'est jamais avalee`() = runTest {
        val d = FakeDepartures(deps)
        val t = FakeTimetables(listOf(tt1, tt2)).also { it.gate = CompletableDeferred() }
        val job = async { runCatching { useCase(d, t)(trip(1, Itinerary(listOf(stepA, stepC)))) } }
        runCurrent()
        assertEquals(2, t.calls.size) // les deux horaires sont demandés et bloqués
        job.cancel()
        runCurrent()
        assertTrue(job.isCancelled)
    }

    @Test
    fun `une exception d'annulation de la source remonte`() = runTest {
        val d = FakeDepartures(deps).also { it.failWith = CancellationException("annulé") }
        val t = FakeTimetables(listOf(tt1))
        val outcome = runCatching { useCase(d, t)(trip(1, Itinerary(listOf(stepA)))) }
        assertTrue(outcome.exceptionOrNull() is CancellationException)
    }

    @Test
    fun `plus de huit passages - plafonne`() = runTest {
        val many = (0 until 12).map { boarding(l1, "0", "j$it", at("09:00").plusSeconds(60L * it)) }
        val d = FakeDepartures(mapOf("A" to many))
        val t = FakeTimetables(listOf(tt1))
        val result = useCase(d, t)(trip(1, Itinerary(listOf(stepA))))
        assertEquals(8, result.itineraries.single().chains.size)
    }
}
