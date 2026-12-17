package dev.karmakat.tbmieux.domain

import dev.karmakat.tbmieux.testutil.TestClock
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetStateBuilderTest {

    private val t0 = Instant.parse("2026-12-15T12:00:00Z") // 13:00 à Paris (hiver)
    private val clock = TestClock(t0)
    private val builder = WidgetStateBuilder(clock)

    private fun favorite(id: Long = 1, stop: String = "S1", line: String = "L1", direction: String = "0", code: String = "1") = Favorite(
        id = id, stopPointRef = stop, lineRef = line, directionRef = direction, stopName = "Manège $stop", lineCode = code,
        directionLabel = "ARTIGUES", position = id.toInt(), createdAt = Instant.EPOCH,
    )

    private fun departure(inMinutes: Long, line: String = "L1", direction: String = "0", journey: String = "J$inMinutes", late: Long = 0, realTime: Boolean = true) = Departure(
        lineRef = line, directionRef = direction, directionName = null, journeyRef = journey,
        expectedAt = if (realTime) t0.plus(Duration.ofMinutes(inMinutes)) else null,
        aimedAt = t0.plus(Duration.ofMinutes(inMinutes - late)),
    )

    /** Arrêt dont la donnée a été reçue [ageSeconds] avant « maintenant ». */
    private fun stop(ref: String = "S1", ageSeconds: Long = 30, vararg departures: Departure): StopDepartures {
        val at = t0.minusSeconds(ageSeconds)
        return StopDepartures(ref, responseAt = at, fetchedAt = at, departures = departures.toList())
    }

    private fun alert(line: String = "L1", channel: AlertChannel = AlertChannel.Perturbation, until: Instant? = null, id: String = "m1") =
        Alert(id, 1, channel, line, "court", "long", until)

    private val noAlerts = AlertCacheState(emptyList(), null, null)

    private fun alerts(vararg list: Alert) = AlertCacheState(list.toList(), t0, t0)

    private fun build(
        stops: List<StopDepartures>,
        favorites: List<Favorite> = listOf(favorite()),
        ids: List<Long> = favorites.map { it.id },
        alertState: AlertCacheState = noAlerts,
        coverage: Map<String, Set<String>> = emptyMap(),
    ) = builder.buildCompact(ids, favorites, stops, alertState, coverage)

    private fun data(state: WidgetState) = state as WidgetState.Data

    // --- Fraîcheur : minutes / heures / grisé -------------------------------------------------------------

    @Test
    fun `donnee de 4 min 59 s - minutes`() {
        val state = data(build(listOf(stop(ageSeconds = 299, departures = arrayOf(departure(10))))))
        assertEquals(WidgetTimeMode.Minutes, state.mode)
        assertEquals(TimeLabel.Minutes(10), state.nextDepartures.first().label)
    }

    @Test
    fun `donnee de 5 min pile - heures`() {
        val state = data(build(listOf(stop(ageSeconds = 300, departures = arrayOf(departure(10))))))
        assertEquals(WidgetTimeMode.Hours, state.mode)
        assertEquals(TimeLabel.Clock(LocalTime.of(13, 10)), state.nextDepartures.first().label)
        assertEquals(LocalTime.of(12, 55), state.lastUpdate)
    }

    @Test
    fun `donnee de 15 min pile - heures non grisees`() {
        val state = data(build(listOf(stop(ageSeconds = 900, departures = arrayOf(departure(10))))))
        assertEquals(WidgetTimeMode.Hours, state.mode)
    }

    @Test
    fun `donnee de 15 min 1 s - grise avec heures`() {
        val state = data(build(listOf(stop(ageSeconds = 901, departures = arrayOf(departure(10))))))
        assertEquals(WidgetTimeMode.Dimmed, state.mode)
        assertTrue(state.nextDepartures.first().label is TimeLabel.Clock)
    }

    @Test
    fun `horloges serveur et appareil qui divergent - jamais de compte a rebours`() {
        val fetched = t0.minusSeconds(10)
        val skewed = StopDepartures("S1", responseAt = fetched.minus(Duration.ofMinutes(3)), fetchedAt = fetched, departures = listOf(departure(10)))
        assertEquals(WidgetTimeMode.Hours, data(build(listOf(skewed))).mode)
    }

    @Test
    fun `passage a 60 min ou plus en heure meme sur donnee fraiche`() {
        val state = data(build(listOf(stop(departures = arrayOf(departure(75))))))
        assertEquals(WidgetTimeMode.Minutes, state.mode)
        assertEquals(TimeLabel.Clock(LocalTime.of(14, 15)), state.nextDepartures.first().label)
    }

    @Test
    fun `a l'approche sous une minute`() {
        val state = data(build(listOf(stop(departures = arrayOf(Departure("L1", "0", null, "J", t0.plusSeconds(40), t0.plusSeconds(40)))))))
        assertEquals(TimeLabel.Approaching, state.nextDepartures.first().label)
    }

    // --- Contenu des passages -----------------------------------------------------------------------------------

    @Test
    fun `au plus trois passages tries, echus ignores`() {
        val state = data(build(listOf(stop(departures = arrayOf(departure(20), departure(-3), departure(5), departure(12))))))
        assertEquals(listOf(5, 12, 20), state.nextDepartures.map { it.minutesAway })
    }

    @Test
    fun `theorique seul - heure marquee non temps reel`() {
        val state = data(build(listOf(stop(departures = arrayOf(departure(8, realTime = false))))))
        val first = state.nextDepartures.first()
        assertEquals(false, first.realTime)
        assertEquals(TimeLabel.Clock(LocalTime.of(13, 8)), first.label)
    }

    @Test
    fun `retard et avance`() {
        val state = data(build(listOf(stop(departures = arrayOf(departure(10, late = 2), departure(15, late = -1))))))
        assertEquals(listOf(2, -1), state.nextDepartures.map { it.deviationMinutes })
    }

    @Test
    fun `seule la ligne et la direction du favori comptent`() {
        val state = data(build(listOf(stop(departures = arrayOf(departure(3, line = "L2"), departure(4, direction = "1"), departure(9))))))
        assertEquals(listOf(9), state.nextDepartures.map { it.minutesAway })
        assertEquals("1", state.favorite.lineCode)
        assertEquals("Manège S1", state.favorite.stopName)
        assertEquals("ARTIGUES", state.favorite.directionLabel)
        assertEquals(1L, state.favorite.favoriteId)
    }

    @Test
    fun `sens suspect - pas de passage montre et aucun marqueur dans l'etat`() {
        // Seule l'autre direction passe : le widget affiche « aucun passage », sans reprendre l'avertissement de E1/E3.
        val state = build(listOf(stop(departures = arrayOf(departure(4, direction = "1")))))
        assertTrue(state is WidgetState.NoDeparture)
    }

    // --- États sans passage -------------------------------------------------------------------------------------------

    @Test
    fun `donnee fraiche sans passage - NoDeparture`() {
        assertTrue(build(listOf(stop(departures = emptyArray()))) is WidgetState.NoDeparture)
    }

    @Test
    fun `donnee ancienne sans passage restant - OutOfDate`() {
        assertTrue(build(listOf(stop(ageSeconds = 600, departures = emptyArray()))) is WidgetState.OutOfDate)
        // Tous les passages sont échus : périmé, pas fin de service.
        assertTrue(build(listOf(stop(ageSeconds = 20, departures = arrayOf(departure(-5))))) is WidgetState.OutOfDate)
    }

    @Test
    fun `arret jamais actualise - NotLoaded`() {
        assertTrue(build(emptyList()) is WidgetState.NotLoaded)
    }

    @Test
    fun `favori ajoute sur un arret deja en cache pour une autre ligne - NotLoaded et pas NoDeparture`() {
        val state = build(listOf(stop(departures = emptyArray())), coverage = mapOf("S1" to setOf("L9")))
        assertTrue(state is WidgetState.NotLoaded)
        assertTrue(build(listOf(stop(departures = emptyArray())), coverage = mapOf("S1" to setOf("L1"))) is WidgetState.NoDeparture)
    }

    @Test
    fun `arret jamais actualise apres un echec - Unavailable, distinct de NotLoaded et de NoDeparture`() {
        val state = builder.buildCompact(listOf(1), listOf(favorite()), emptyList(), noAlerts, emptyMap(), refreshFailed = true)
        assertTrue(state is WidgetState.Unavailable)
        // Avec un cache, l'échec ne masque jamais la donnée.
        val cached = builder.buildCompact(listOf(1), listOf(favorite()), listOf(stop(departures = arrayOf(departure(10)))), noAlerts, emptyMap(), refreshFailed = true)
        assertTrue(cached is WidgetState.Data)
        // Donnée fraîche sans passage : « aucun passage », jamais « indisponible ».
        val night = builder.buildCompact(listOf(1), listOf(favorite()), listOf(stop()), noAlerts, emptyMap(), refreshFailed = true)
        assertTrue(night is WidgetState.NoDeparture)
    }

    @Test
    fun `favori obsolete - Obsolete, sans passage meme avec un cache`() {
        val obsolete = favorite().copy(obsolete = true)
        val state = build(listOf(stop(departures = arrayOf(departure(10)))), favorites = listOf(obsolete))
        assertTrue(state is WidgetState.Obsolete)
        assertEquals("1", state.favorite!!.lineCode)
    }

    @Test
    fun `aucun favori configure - Empty`() {
        assertEquals(WidgetState.Empty, build(emptyList(), ids = emptyList()))
    }

    @Test
    fun `favori supprime - Empty, ou le suivant s'il en reste un`() {
        assertEquals(WidgetState.Empty, build(emptyList(), favorites = emptyList(), ids = listOf(1)))
        val second = favorite(id = 2, stop = "S2", code = "7")
        val states = builder.buildAll(listOf(1, 2), listOf(second), listOf(stop("S2", departures = arrayOf(departure(6)))), noAlerts)
        assertEquals(1, states.size)
        assertEquals(2L, states.single().favorite!!.favoriteId)
    }

    @Test
    fun `l'ordre configure est respecte et les doublons ignores`() {
        val favorites = listOf(favorite(1, "S1"), favorite(2, "S2", code = "7"))
        val stops = listOf(stop("S1", departures = arrayOf(departure(5))), stop("S2", departures = arrayOf(departure(6, journey = "x"))))
        val states = builder.buildAll(listOf(2, 1, 2), favorites, stops, noAlerts)
        assertEquals(listOf(2L, 1L), states.map { it.favorite!!.favoriteId })
    }

    @Test
    fun `Empty n'a pas de favori`() {
        assertNull(WidgetState.Empty.favorite)
    }

    // --- Perturbations --------------------------------------------------------------------------------------------

    @Test
    fun `perturbation, information et aucune`() {
        val stops = listOf(stop(departures = arrayOf(departure(5))))
        assertEquals(AlertLevel.Perturbation, data(build(stops, alertState = alerts(alert()))).favorite.alert)
        assertEquals(AlertLevel.Information, data(build(stops, alertState = alerts(alert(channel = AlertChannel.Information)))).favorite.alert)
        assertEquals(AlertLevel.None, data(build(stops, alertState = noAlerts)).favorite.alert)
    }

    @Test
    fun `la perturbation l'emporte sur l'information de la meme ligne`() {
        val stops = listOf(stop(departures = arrayOf(departure(5))))
        val state = alerts(alert(channel = AlertChannel.Information, id = "a"), alert(channel = AlertChannel.Perturbation, id = "b"))
        assertEquals(AlertLevel.Perturbation, data(build(stops, alertState = state)).favorite.alert)
    }

    @Test
    fun `message echu ou d'une autre ligne ignore`() {
        val stops = listOf(stop(departures = arrayOf(departure(5))))
        assertEquals(AlertLevel.None, data(build(stops, alertState = alerts(alert(until = t0)))).favorite.alert) // fin atteinte : plus actif
        assertEquals(AlertLevel.None, data(build(stops, alertState = alerts(alert(line = "L2")))).favorite.alert)
        assertEquals(AlertLevel.Perturbation, data(build(stops, alertState = alerts(alert(until = t0.plusSeconds(1))))).favorite.alert)
    }

    @Test
    fun `message sans fin de validite ignore quand le cache date de plus de 24 h`() {
        val stops = listOf(stop(departures = arrayOf(departure(5))))
        val old = AlertCacheState(listOf(alert()), t0.minus(Duration.ofHours(25)), t0.minus(Duration.ofHours(25)))
        assertEquals(AlertLevel.None, data(build(stops, alertState = old)).favorite.alert)
    }

    @Test
    fun `l'indicateur existe aussi sans passage`() {
        val state = build(listOf(stop(departures = emptyArray())), alertState = alerts(alert())) as WidgetState.NoDeparture
        assertEquals(AlertLevel.Perturbation, state.favorite.alert)
    }

    // --- Minuit et changement d'heure (via l'horloge de Paris du présentateur) -----------------------------------------

    @Test
    fun `passage apres minuit - heure de Paris`() {
        clock.now = Instant.parse("2026-12-15T22:50:00Z")
        val at = Instant.parse("2026-12-15T23:30:00Z") // 00:30 le 16 à Paris
        val s = StopDepartures("S1", clock.now, clock.now, listOf(Departure("L1", "0", null, "J", at, at)))
        val state = data(build(listOf(s)))
        assertEquals(LocalTime.of(23, 50), state.lastUpdate)
        assertEquals(TimeLabel.Minutes(40), state.nextDepartures.first().label)
        // Même passage, donnée de 6 min : heure absolue de l'autre côté de minuit.
        clock.now = clock.now.plus(Duration.ofMinutes(6))
        assertEquals(TimeLabel.Clock(LocalTime.of(0, 30)), data(build(listOf(s))).nextDepartures.first().label)
    }

    @Test
    fun `passage a l'heure d'ete - 01h59 puis 03h01`() {
        clock.now = Instant.parse("2027-03-28T00:40:00Z") // 01:40 CET
        val fetched = clock.now.minus(Duration.ofMinutes(6))
        val before = Instant.parse("2027-03-28T00:59:00Z") // 01:59 CET
        val after = Instant.parse("2027-03-28T01:01:00Z") // 03:01 CEST (02:00 n'existe pas)
        val s = StopDepartures("S1", fetched, fetched, listOf(Departure("L1", "0", null, "A", before, before), Departure("L1", "0", null, "B", after, after)))
        val state = data(build(listOf(s)))
        assertEquals(listOf(LocalTime.of(1, 59), LocalTime.of(3, 1)), state.nextDepartures.map { it.clockTime })
        assertEquals(LocalTime.of(1, 34), state.lastUpdate)
    }

    // --- Redessin au passage du temps ----------------------------------------------------------------------------------

    private fun transition(ageSeconds: Long, vararg departures: Departure): Duration? =
        nextTimeTransition(listOf(build(listOf(stop(ageSeconds = ageSeconds, departures = departures)))), t0)

    @Test
    fun `prochaine bascule - 5 min puis 15 min apres la donnee, puis l'heure du passage une fois grise`() {
        val far = departure(120)
        assertEquals(Duration.ofSeconds(270), transition(30, far))
        assertEquals(Duration.ofSeconds(1), transition(299, far))
        assertEquals(Duration.ofSeconds(601), transition(300, far)) // 10 min avant le grisage, + 1 s
        assertEquals(Duration.ofSeconds(1), transition(900, far))
        // Grise : plus de bascule d'age, seule reste l'heure du passage affiche (120 min plus tard).
        assertEquals(Duration.ofMinutes(120), transition(901, far))
        assertNull(nextTimeTransition(listOf(WidgetState.Empty, WidgetState.NotLoaded(WidgetFavorite(1, "1", "A", "B", AlertLevel.None))), t0))
    }

    @Test
    fun `donnee fraiche sans passage - bascule en donnees trop anciennes a 5 min`() {
        val noDeparture = build(listOf(stop(ageSeconds = 60)))
        assertTrue(noDeparture is WidgetState.NoDeparture)
        assertEquals(Duration.ofSeconds(240), nextTimeTransition(listOf(noDeparture), t0))
        // Une fois bascule (5 min), l'etat est « perime » et plus aucun redessin n'est a prevoir.
        val outOfDate = build(listOf(stop(ageSeconds = 300)))
        assertTrue(outOfDate is WidgetState.OutOfDate)
        assertNull(nextTimeTransition(listOf(outOfDate), t0))
    }

    @Test
    fun `modes heures et grise - redessin a l'heure du prochain passage affiche`() {
        val soon = departure(3)
        // Heures (age 6 min) : le passage dans 3 min (avant le grisage dans 9 min) fixe la prochaine echeance.
        assertEquals(Duration.ofMinutes(3), transition(360, departure(8), soon))
        // Grise (age 20 min) : seule l'heure du passage compte.
        assertEquals(Duration.ofMinutes(3), transition(1200, soon, departure(10)))
        // Passage plus lointain que le grisage : le grisage passe d'abord.
        assertEquals(Duration.ofSeconds(541), transition(360, departure(30)))
    }

    @Test
    fun `passage a la seconde pres - delai exact, pas d'avance`() {
        val exact = Departure("L1", "0", null, "J", expectedAt = t0.plusSeconds(100), aimedAt = t0.plusSeconds(100))
        assertEquals(Duration.ofSeconds(100), transition(600, exact))
        // Un passage deja echu n'est plus affiche : il ne declenche rien.
        assertNull(transition(1200, departure(0)))
    }

    @Test
    fun `plusieurs etats - la plus proche echeance l'emporte`() {
        val states = listOf(
            build(listOf(stop(ageSeconds = 60))),
            build(listOf(stop(ageSeconds = 30, departures = arrayOf(departure(1))))),
        )
        assertEquals(Duration.ofSeconds(60), nextTimeTransition(states, t0))
    }
}
