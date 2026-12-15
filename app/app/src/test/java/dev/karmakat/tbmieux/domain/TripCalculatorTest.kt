package dev.karmakat.tbmieux.domain

import dev.karmakat.tbmieux.testutil.at
import dev.karmakat.tbmieux.testutil.boarding
import dev.karmakat.tbmieux.testutil.jc
import dev.karmakat.tbmieux.testutil.journey
import dev.karmakat.tbmieux.testutil.step
import dev.karmakat.tbmieux.testutil.timetable
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripCalculatorTest {

    private val l1 = "L1"
    private val l2 = "L2"

    // Ligne L1 sens 0 : A -> B -> C ; ligne L2 sens 0 : C -> D -> E.
    private val oneStep = Itinerary(listOf(step(l1, "A", "0", "C")))
    private val twoSteps = Itinerary(listOf(step(l1, "A", "0", "C"), step(l2, "C", "0", "E", margin = 2)))

    private fun tt1(vararg j: EstimatedJourney) = timetable(l1, "0", *j)
    private fun tt2(vararg j: EstimatedJourney) = timetable(l2, "0", *j)

    private fun lookup(vararg tts: EstimatedTimetable): (String, String) -> EstimatedTimetable? =
        { l, d -> tts.firstOrNull { it.lineRef == l && it.directionRef == d } }

    private fun l1Journey(ref: String, depA: String, arrC: String, expectedDep: String? = depA, expectedArr: String? = arrC, cancelled: Boolean = false) =
        journey(
            ref, l1, "0",
            jc("A", at(depA), expectedDep?.let(::at)),
            jc("B", at(depA).plus(Duration.ofMinutes(3))),
            jc("C", at(arrC), expectedArr?.let(::at)),
            cancelled = cancelled,
        )

    private fun l2Journey(ref: String, depC: String, arrE: String) =
        journey(ref, l2, "0", jc("C", at(depC)), jc("D", at(depC).plus(Duration.ofMinutes(4))), jc("E", at(arrE)))

    private fun calc(it: Itinerary, deps: List<Departure>, vararg tts: EstimatedTimetable) =
        TripCalculator.compute(it, deps, lookup(*tts))

    @Test
    fun `une etape - depart arrivee et duree`() {
        val result = calc(
            oneStep,
            listOf(boarding(l1, "0", "j1", at("08:10"))),
            tt1(l1Journey("j1", "08:10", "08:25")),
        )
        val chain = result.chains.single() as ChainOutcome.Complete
        assertEquals(at("08:10"), chain.departureAt)
        assertEquals(at("08:25"), chain.arrivalAt)
        assertEquals(Duration.ofMinutes(15), chain.totalDuration)
        assertNull(chain.legs[0].waitBefore)
        assertFalse(chain.hasTheoreticalTimes)
    }

    @Test
    fun `correspondance - premiere course a l'arrivee plus la marge ou apres`() {
        // Arrivée en C à 08:25, marge 2 min : prêt à 08:27. La course de 08:26 est ratée, celle de 08:30 est prise.
        val result = calc(
            twoSteps,
            listOf(boarding(l1, "0", "j1", at("08:10"))),
            tt1(l1Journey("j1", "08:10", "08:25")),
            tt2(l2Journey("k0", "08:20", "08:35"), l2Journey("k1", "08:26", "08:40"), l2Journey("k2", "08:30", "08:45"), l2Journey("k3", "08:50", "09:05")),
        )
        val chain = result.chains.single() as ChainOutcome.Complete
        val second = chain.legs[1]
        assertEquals("k2:LOC", second.vehicleJourneyRef)
        assertEquals(at("08:30"), second.boardAt)
        assertEquals(Duration.ofMinutes(5), second.waitBefore) // 08:25 -> 08:30, marge comprise
        assertEquals(2, second.marginMinutes)
        assertEquals(at("08:45"), chain.arrivalAt)
        assertEquals(Duration.ofMinutes(35), chain.totalDuration)
    }

    @Test
    fun `correspondance - depart exactement a arrivee plus marge est accepte`() {
        val result = calc(
            twoSteps,
            listOf(boarding(l1, "0", "j1", at("08:10"))),
            tt1(l1Journey("j1", "08:10", "08:25")),
            tt2(l2Journey("k1", "08:27", "08:40")),
        )
        val chain = result.chains.single() as ChainOutcome.Complete
        assertEquals(Duration.ofMinutes(2), chain.legs[1].waitBefore)
    }

    @Test
    fun `correspondance - marge zero accepte un depart a l'arrivee`() {
        val itinerary = Itinerary(listOf(step(l1, "A", "0", "C"), step(l2, "C", "0", "E", margin = 0)))
        val result = calc(
            itinerary,
            listOf(boarding(l1, "0", "j1", at("08:10"))),
            tt1(l1Journey("j1", "08:10", "08:25")),
            tt2(l2Journey("k1", "08:25", "08:40")),
        )
        assertEquals(Duration.ZERO, (result.chains.single() as ChainOutcome.Complete).legs[1].waitBefore)
    }

    @Test
    fun `la marge de la premiere etape est ignoree`() {
        val itinerary = Itinerary(listOf(step(l1, "A", "0", "C", margin = 10)))
        assertEquals(0, itinerary.marginBefore(0))
        val chain = calc(itinerary, listOf(boarding(l1, "0", "j1", at("08:10"))), tt1(l1Journey("j1", "08:10", "08:25")))
            .chains.single() as ChainOutcome.Complete
        assertEquals(0, chain.legs[0].marginMinutes)
        assertEquals(at("08:10"), chain.departureAt)
    }

    @Test
    fun `trois etapes - chaine complete et attentes`() {
        val itinerary = Itinerary(
            listOf(step(l1, "A", "0", "C"), step(l2, "C", "0", "E", margin = 1), step("L3", "E", "0", "G", margin = 3)),
        )
        val l3 = timetable("L3", "0", journey("m1", "L3", "0", jc("E", at("08:44")), jc("G", at("09:00"))), journey("m2", "L3", "0", jc("E", at("08:46")), jc("G", at("09:02"))))
        val chain = calc(
            itinerary,
            listOf(boarding(l1, "0", "j1", at("08:10"))),
            tt1(l1Journey("j1", "08:10", "08:25")),
            tt2(l2Journey("k1", "08:26", "08:40")),
            l3,
        ).chains.single() as ChainOutcome.Complete
        // L2 arrive en E à 08:40 ; prêt à 08:43 ; m1 part à 08:44.
        assertEquals(listOf(null, Duration.ofMinutes(1), Duration.ofMinutes(4)), chain.legs.map { it.waitBefore })
        assertEquals(at("09:00"), chain.arrivalAt)
        assertEquals(Duration.ofMinutes(50), chain.totalDuration)
    }

    @Test
    fun `arret de descente absent de la course`() {
        val noC = journey("j1", l1, "0", jc("A", at("08:10")), jc("B", at("08:13")))
        val failed = calc(oneStep, listOf(boarding(l1, "0", "j1", at("08:10"))), tt1(noC)).chains.single() as ChainOutcome.Failed
        assertEquals(ChainFailure.AlightStopNotServed, failed.reason)
        assertEquals(0, failed.stepIndex)
        assertFalse(failed.isInvalidItinerary)
    }

    @Test
    fun `arret de descente avant la montee - itineraire invalide explicite`() {
        val reversed = Itinerary(listOf(step(l1, "C", "0", "A")))
        val result = calc(
            reversed,
            listOf(boarding(l1, "0", "j1", at("08:25"))),
            tt1(l1Journey("j1", "08:10", "08:25")),
        )
        val failed = result.chains.single() as ChainOutcome.Failed
        assertEquals(ChainFailure.AlightBeforeBoard, failed.reason)
        assertTrue(failed.isInvalidItinerary)
        assertTrue(result.isInvalid)
        assertTrue(result.hasNoDeparture)
    }

    @Test
    fun `descente avant montee sur l'etape de correspondance - invalide`() {
        val itinerary = Itinerary(listOf(step(l1, "A", "0", "C"), step(l2, "E", "0", "C")))
        val failed = calc(
            itinerary,
            listOf(boarding(l1, "0", "j1", at("08:10"))),
            tt1(l1Journey("j1", "08:10", "08:25")),
            // Cette course ne passe pas par E avant C : C, D, E.
            tt2(l2Journey("k1", "08:30", "08:45")),
        ).chains.single() as ChainOutcome.Failed
        assertEquals(ChainFailure.AlightBeforeBoard, failed.reason)
        assertEquals(1, failed.stepIndex)
    }

    @Test
    fun `course annulee a la premiere etape`() {
        val result = calc(
            oneStep,
            listOf(boarding(l1, "0", "j1", at("08:10")), boarding(l1, "0", "j2", at("08:20"))),
            tt1(l1Journey("j1", "08:10", "08:25", cancelled = true), l1Journey("j2", "08:20", "08:35")),
        )
        assertEquals(ChainFailure.Cancelled, (result.chains[0] as ChainOutcome.Failed).reason)
        assertEquals(at("08:35"), result.firstComplete!!.arrivalAt)
    }

    @Test
    fun `course de correspondance annulee - la suivante est prise`() {
        val cancelled = journey("k1", l2, "0", jc("C", at("08:30")), jc("E", at("08:45")), cancelled = true)
        val chain = calc(
            twoSteps,
            listOf(boarding(l1, "0", "j1", at("08:10"))),
            tt1(l1Journey("j1", "08:10", "08:25")),
            tt2(cancelled, l2Journey("k2", "08:40", "08:55")),
        ).chains.single() as ChainOutcome.Complete
        assertEquals("k2:LOC", chain.legs[1].vehicleJourneyRef)
    }

    @Test
    fun `aucune course de correspondance - resultat explicite sans exception`() {
        val result = calc(
            twoSteps,
            listOf(boarding(l1, "0", "j1", at("08:10"))),
            tt1(l1Journey("j1", "08:10", "08:25")),
            tt2(l2Journey("k0", "08:00", "08:15")), // fin de service : plus rien après 08:27
        )
        val failed = result.chains.single() as ChainOutcome.Failed
        assertEquals(ChainFailure.NoDeparture, failed.reason)
        assertEquals(1, failed.stepIndex)
        assertTrue(result.hasNoDeparture)
        assertFalse(result.isInvalid)
    }

    @Test
    fun `arret de correspondance jamais desservi par la ligne suivante`() {
        val other = timetable(l2, "0", journey("k1", l2, "0", jc("X", at("08:30")), jc("E", at("08:45"))))
        val failed = calc(twoSteps, listOf(boarding(l1, "0", "j1", at("08:10"))), tt1(l1Journey("j1", "08:10", "08:25")), other)
            .chains.single() as ChainOutcome.Failed
        assertEquals(ChainFailure.BoardStopNotServed, failed.reason)
    }

    @Test
    fun `horaire de la correspondance indisponible ou course inconnue`() {
        val deps = listOf(boarding(l1, "0", "j1", at("08:10")), boarding(l1, "0", "inconnue", at("08:20")), boarding(l1, "0", null, at("08:30")))
        val result = calc(twoSteps, deps, tt1(l1Journey("j1", "08:10", "08:25")))
        assertEquals(ChainFailure.TimetableUnavailable, (result.chains[0] as ChainOutcome.Failed).reason)
        assertEquals(1, (result.chains[0] as ChainOutcome.Failed).stepIndex)
        val noL1 = calc(twoSteps, deps)
        assertTrue(noL1.chains.all { (it as ChainOutcome.Failed).reason == ChainFailure.TimetableUnavailable })
        val unknown = calc(oneStep, deps, tt1(l1Journey("j1", "08:10", "08:25")))
        assertEquals(listOf(ChainFailure.JourneyUnknown, ChainFailure.JourneyUnknown), unknown.chains.drop(1).map { (it as ChainOutcome.Failed).reason })
    }

    @Test
    fun `heure theorique quand le temps reel est absent ou aberrant`() {
        // Pas de temps réel à l'arrivée -> théorique, signalé.
        val noRealtime = calc(
            oneStep,
            listOf(boarding(l1, "0", "j1", at("08:10"))),
            tt1(l1Journey("j1", "08:10", "08:25", expectedArr = null)),
        ).chains.single() as ChainOutcome.Complete
        assertTrue(noRealtime.departureRealtime)
        assertFalse(noRealtime.arrivalRealtime)
        assertTrue(noRealtime.hasTheoreticalTimes)

        // Arrivée prévue 20 min avant la théorique : aberrante, on retombe sur la théorique.
        val aberrant = calc(
            oneStep,
            listOf(boarding(l1, "0", "j1", at("08:10"))),
            tt1(l1Journey("j1", "08:10", "08:25", expectedArr = "08:05")),
        ).chains.single() as ChainOutcome.Complete
        assertEquals(at("08:25"), aberrant.arrivalAt)
        assertFalse(aberrant.arrivalRealtime)

        // Retard plausible : le temps réel est retenu.
        val late = calc(
            oneStep,
            listOf(boarding(l1, "0", "j1", at("08:10"))),
            tt1(l1Journey("j1", "08:10", "08:25", expectedArr = "08:31")),
        ).chains.single() as ChainOutcome.Complete
        assertEquals(at("08:31"), late.arrivalAt)
        assertTrue(late.arrivalRealtime)
    }

    @Test
    fun `depart theorique de stop-monitoring signale`() {
        val chain = calc(
            oneStep,
            listOf(boarding(l1, "0", "j1", expected = null, aimed = at("08:10"))),
            tt1(l1Journey("j1", "08:10", "08:25")),
        ).chains.single() as ChainOutcome.Complete
        assertFalse(chain.departureRealtime)
        assertTrue(chain.hasTheoreticalTimes)
        assertEquals(at("08:10"), chain.departureAt)
    }

    @Test
    fun `temps reel utilise pour la correspondance`() {
        // L'arrivée réelle en C est 08:31 (théorique 08:25) : prêt à 08:33, la course de 08:30 est ratée.
        val chain = calc(
            twoSteps,
            listOf(boarding(l1, "0", "j1", at("08:10"))),
            tt1(l1Journey("j1", "08:10", "08:25", expectedArr = "08:31")),
            tt2(l2Journey("k1", "08:30", "08:45"), l2Journey("k2", "08:35", "08:50")),
        ).chains.single() as ChainOutcome.Complete
        assertEquals("k2:LOC", chain.legs[1].vehicleJourneyRef)
        assertEquals(Duration.ofMinutes(4), chain.legs[1].waitBefore)
    }

    @Test
    fun `passage de minuit - arrivee et correspondance le lendemain`() {
        // 23:50 UTC = 00:50 à Paris le 16 ; la correspondance part après minuit UTC.
        val chain = calc(
            twoSteps,
            listOf(boarding(l1, "0", "j1", at("23:40"))),
            timetable(
                l1, "0",
                journey("j1", l1, "0", jc("A", at("23:40")), jc("C", at("00:05", day = 16))),
            ),
            timetable(
                l2, "0",
                journey("k0", l2, "0", jc("C", at("23:55")), jc("E", at("00:10", day = 16))),
                journey("k1", l2, "0", jc("C", at("00:10", day = 16)), jc("E", at("00:30", day = 16))),
            ),
        ).chains.single() as ChainOutcome.Complete
        assertEquals("k1:LOC", chain.legs[1].vehicleJourneyRef)
        assertEquals(Duration.ofMinutes(5), chain.legs[1].waitBefore)
        assertEquals(Duration.ofMinutes(50), chain.totalDuration)
        assertEquals(at("00:30", day = 16), chain.arrivalAt)
    }

    @Test
    fun `fin de service - le dernier depart disponible n'a pas de suivant`() {
        val deps = listOf(boarding(l1, "0", "j1", at("08:10")), boarding(l1, "0", "j2", at("08:30")), boarding(l1, "0", "j3", at("08:50")))
        val result = calc(
            twoSteps,
            deps,
            tt1(l1Journey("j1", "08:10", "08:25"), l1Journey("j2", "08:30", "08:45"), l1Journey("j3", "08:50", "09:05")),
            tt2(l2Journey("k1", "08:30", "08:45"), l2Journey("k2", "08:50", "09:05")), // rien après 08:50
        )
        assertEquals(3, result.chains.size)
        val complete = result.completeChains
        assertEquals(2, complete.size) // la 3e chaîne (arrivée 09:05, prête à 09:07) n'a pas de correspondance
        assertEquals(ChainFailure.NoDeparture, (result.chains[2] as ChainOutcome.Failed).reason)
        assertNull(result.previousOf(complete[0]))
        assertEquals(complete[1], result.nextOf(complete[0]))
        assertEquals(complete[0], result.previousOf(complete[1]))
        assertNull(result.nextOf(complete[1]))
    }

    @Test
    fun `precedent et suivant recalculent la chaine entiere`() {
        val deps = listOf(boarding(l1, "0", "j1", at("08:10")), boarding(l1, "0", "j2", at("08:30")))
        val result = calc(
            twoSteps,
            deps,
            tt1(l1Journey("j1", "08:10", "08:25"), l1Journey("j2", "08:30", "08:45")),
            tt2(l2Journey("k1", "08:30", "08:50"), l2Journey("k2", "08:50", "09:10")),
        )
        val first = result.firstComplete!!
        val next = result.nextOf(first)!!
        assertEquals("k1:LOC", first.legs[1].vehicleJourneyRef)
        assertEquals("k2:LOC", next.legs[1].vehicleJourneyRef) // arrivée 08:45 + 2 : k1 (08:30) raté
        assertEquals(at("09:10"), next.arrivalAt)
    }

    @Test
    fun `les passages sont tries par heure et les autres lignes ignores`() {
        val deps = listOf(
            boarding(l1, "0", "j2", at("08:30")),
            boarding(l1, "0", "j1", at("08:10")),
            boarding(l1, "1", "jx", at("08:05")),
            boarding("AUTRE", "0", "jy", at("08:06")),
        )
        val result = calc(oneStep, deps, tt1(l1Journey("j1", "08:10", "08:25"), l1Journey("j2", "08:30", "08:45")))
        assertEquals(listOf(at("08:10"), at("08:30")), result.chains.map { it.departureAt })
    }

    @Test
    fun `aucun passage - resultat vide sans exception`() {
        val result = calc(oneStep, emptyList(), tt1())
        assertTrue(result.chains.isEmpty())
        assertTrue(result.hasNoDeparture)
        assertNull(result.firstComplete)
    }

    @Test
    fun `plus rapide - arrivee la plus tot et egalite au premier`() {
        fun result(arrival: String?) = ItineraryResult(
            oneStep,
            if (arrival == null) emptyList() else listOf(
                ChainOutcome.Complete(
                    listOf(
                        StepLeg(0, oneStep.steps[0], "j:LOC", at("08:00"), true, at(arrival), true, 0, null),
                    ),
                ),
            ),
        )
        assertEquals(1, fastestItineraryIndex(listOf(result("08:40"), result("08:30"), result("08:50"))))
        assertEquals(0, fastestItineraryIndex(listOf(result("08:30"), result("08:30"))))
        assertEquals(1, fastestItineraryIndex(listOf(result(null), result("09:00"))))
        assertNull(fastestItineraryIndex(listOf(result(null), result(null))))
        assertNull(fastestItineraryIndex(emptyList()))
    }

    @Test
    fun `le plus rapide compare l'arrivee et non la duree`() {
        // L'itinéraire 0 part plus tôt (durée plus longue) mais arrive en même temps : égalité -> le premier.
        val a = calc(oneStep, listOf(boarding(l1, "0", "j1", at("08:00"))), tt1(l1Journey("j1", "08:00", "08:30")))
        val b = calc(oneStep, listOf(boarding(l1, "0", "j2", at("08:20"))), tt1(l1Journey("j2", "08:20", "08:30")))
        assertEquals(0, fastestItineraryIndex(listOf(a, b)))
        assertEquals(0, fastestItineraryIndex(listOf(b, a)))
    }

    @Test
    fun `arret de montee present deux fois - l'occurrence suivie par la descente est retenue`() {
        val loop = journey("j1", l1, "0", jc("A", at("08:10")), jc("C", at("08:20")), jc("A", at("08:30")), jc("B", at("08:35")), jc("C", at("08:40")))
        val chain = calc(oneStep, listOf(boarding(l1, "0", "j1", at("08:30"))), tt1(loop)).chains.single() as ChainOutcome.Complete
        assertEquals(at("08:40"), chain.arrivalAt)
        val early = calc(oneStep, listOf(boarding(l1, "0", "j1", at("08:10"))), tt1(loop)).chains.single() as ChainOutcome.Complete
        assertEquals(at("08:20"), early.arrivalAt)
    }
}
