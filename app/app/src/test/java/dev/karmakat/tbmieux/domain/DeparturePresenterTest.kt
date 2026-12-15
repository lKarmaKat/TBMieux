package dev.karmakat.tbmieux.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeparturePresenterTest {
    private val presenter = DeparturePresenter()
    private val now = Instant.parse("2026-12-15T12:00:00Z") // 13:00 à Paris (CET, UTC+1)

    private fun dep(
        expected: Instant?,
        aimed: Instant? = expected,
        journey: String? = "J",
        line: String = "L1",
        direction: String = "0",
    ) = Departure(line, direction, "Dir $direction", journey, expected, aimed)

    private fun inSeconds(seconds: Long, from: Instant = now): Instant = from.plusSeconds(seconds)

    private fun labelAt(seconds: Long, showClock: Boolean = false) =
        presenter.present(dep(inSeconds(seconds)), now, showClock)?.label

    // --- Minutes restantes -------------------------------------------------------------

    @Test
    fun `passage a 0 seconde ou deja passe disparait`() {
        assertNull(presenter.present(dep(inSeconds(0)), now))
        assertNull(presenter.present(dep(inSeconds(-1)), now))
        assertNull(presenter.present(dep(inSeconds(-3600)), now))
    }

    @Test
    fun `moins d'une minute est a l'approche`() {
        assertEquals(TimeLabel.Approaching, labelAt(1))
        assertEquals(TimeLabel.Approaching, labelAt(59))
        assertEquals(TimeLabel.Approaching, presenter.present(dep(now.plusMillis(1)), now)?.label)
        assertEquals(TimeLabel.Approaching, presenter.present(dep(now.plusMillis(59_999)), now)?.label)
    }

    @Test
    fun `minutes restantes arrondies a la minute inferieure`() {
        assertEquals(TimeLabel.Minutes(1), labelAt(60))
        assertEquals(TimeLabel.Minutes(1), labelAt(119))
        assertEquals(TimeLabel.Minutes(2), labelAt(120))
        assertEquals(TimeLabel.Minutes(4), labelAt(4 * 60 + 59))
        assertEquals(TimeLabel.Minutes(59), labelAt(3599))
    }

    @Test
    fun `a partir de 60 minutes l'heure de passage remplace les minutes`() {
        // 12:00Z + 3600 s = 13:00Z = 14:00 à Paris
        assertEquals(TimeLabel.Clock(LocalTime.of(14, 0)), labelAt(3600))
        assertEquals(TimeLabel.Clock(LocalTime.of(14, 0)), labelAt(3659))
        assertEquals(TimeLabel.Clock(LocalTime.of(14, 32)), labelAt(92 * 60))
    }

    @Test
    fun `l'heure est convertie d'UTC en heure de Paris, secondes ignorees`() {
        val display = presenter.present(dep(Instant.parse("2026-12-15T13:31:59Z")), now)!!
        assertEquals(LocalTime.of(14, 31), display.clockTime) // hiver : UTC+1
        assertEquals("14:31", display.clockTime.formatClock())
        val summer = Instant.parse("2026-07-15T10:00:00Z") // été : UTC+2
        val s = presenter.present(dep(Instant.parse("2026-07-15T10:05:00Z")), summer)!!
        assertEquals("12:05", s.clockTime.formatClock())
        assertEquals(5, s.minutesAway)
    }

    @Test
    fun `formatage HH mm avec zeros`() {
        assertEquals("00:05", LocalTime.of(0, 5).formatClock())
        assertEquals("09:07", LocalTime.of(9, 7).formatClock())
    }

    // --- Écart avec le théorique ---------------------------------------------------------

    @Test
    fun `ecart affiche seulement a partir d'une minute`() {
        val aimed = inSeconds(600)
        fun deviation(deltaSeconds: Long) = presenter.present(dep(aimed.plusSeconds(deltaSeconds), aimed), now)!!.deviationMinutes
        assertNull(deviation(0))
        assertNull(deviation(59))
        assertNull(deviation(-50)) // 50 s d'avance observées dans specs/04 : rien à afficher
        assertEquals(1, deviation(60))
        assertEquals(1, deviation(119))
        assertEquals(2, deviation(120))
        assertEquals(-1, deviation(-60))
        assertEquals(-1, deviation(-119))
        assertEquals(-2, deviation(-125))
        assertNull(presenter.present(dep(aimed.plusMillis(-59_500), aimed), now)!!.deviationMinutes)
    }

    @Test
    fun `l'ecart ne change pas le libelle des minutes`() {
        val d = presenter.present(dep(inSeconds(240), aimed = inSeconds(120)), now)!!
        assertEquals(TimeLabel.Minutes(4), d.label)
        assertEquals(2, d.deviationMinutes)
        assertTrue(d.realTime)
    }

    // --- Théorique seul -------------------------------------------------------------------

    @Test
    fun `horaire theorique seul affiche en heure et jamais en minutes`() {
        val d = presenter.present(dep(expected = null, aimed = inSeconds(240)), now)!!
        assertFalse(d.realTime)
        assertEquals(TimeLabel.Clock(LocalTime.of(13, 4)), d.label) // pas « 4 min »
        assertNull(d.deviationMinutes)
        assertEquals(4, d.minutesAway)
    }

    @Test
    fun `horaire theorique seul deja passe disparait, passage sans aucune heure aussi`() {
        assertNull(presenter.present(dep(expected = null, aimed = inSeconds(-10)), now))
        assertNull(presenter.present(dep(expected = null, aimed = null), now))
    }

    @Test
    fun `heure prevue seule sans theorique pas d'ecart`() {
        val d = presenter.present(dep(expected = inSeconds(300), aimed = null), now)!!
        assertTrue(d.realTime)
        assertNull(d.deviationMinutes)
        assertEquals(TimeLabel.Minutes(5), d.label)
    }

    // --- Mode « heures » (donnée ancienne) ----------------------------------------------------

    @Test
    fun `donnee de plus de 5 minutes affiche des heures meme pour un passage imminent`() {
        assertEquals(TimeLabel.Clock(LocalTime.of(13, 0)), labelAt(30, showClock = true))
        assertEquals(TimeLabel.Clock(LocalTime.of(13, 4)), labelAt(240, showClock = true))
        // L'exclusion des échus reste valable en mode heures.
        assertNull(presenter.present(dep(inSeconds(0)), now, showClockTimes = true))
    }

    // --- Tri, limite, minuit ------------------------------------------------------------------

    @Test
    fun `tri par heure, echus exclus, limite appliquee`() {
        val list = listOf(
            dep(inSeconds(900), journey = "C"),
            dep(inSeconds(-30), journey = "passe"),
            dep(inSeconds(60), journey = "A"),
            dep(inSeconds(600), journey = "B"),
            dep(expected = null, aimed = inSeconds(300), journey = "T"),
        )
        assertEquals(listOf("A", "T", "B", "C"), presenter.presentAll(list, now).map { it.journeyRef })
        assertEquals(listOf("A", "T"), presenter.presentAll(list, now, limit = 2).map { it.journeyRef })
        assertEquals(emptyList<DepartureDisplay>(), presenter.presentAll(emptyList(), now))
    }

    @Test
    fun `passage de minuit`() {
        val lateNow = Instant.parse("2026-12-15T22:50:00Z") // 23:50 à Paris
        val list = listOf(
            dep(Instant.parse("2026-12-15T23:30:00Z"), journey = "apres-minuit"), // 00:30 le lendemain
            dep(Instant.parse("2026-12-15T22:58:00Z"), journey = "avant-minuit"), // 23:58
        )
        val shown = presenter.presentAll(list, lateNow)
        assertEquals(listOf("avant-minuit", "apres-minuit"), shown.map { it.journeyRef })
        assertEquals(TimeLabel.Minutes(8), shown[0].label)
        assertEquals(TimeLabel.Minutes(40), shown[1].label)
        assertEquals(LocalTime.of(0, 30), shown[1].clockTime)
        // Plus d'une heure avant : l'heure s'affiche « 00:30 », jour suivant à Paris.
        val farther = presenter.present(dep(Instant.parse("2026-12-15T23:30:00Z")), Instant.parse("2026-12-15T22:00:00Z"))!!
        assertEquals(TimeLabel.Clock(LocalTime.of(0, 30)), farther.label)
        assertEquals(90, farther.minutesAway)
        // Une heure d'UTC « avant minuit » est déjà le jour suivant à Paris.
        val d = presenter.present(dep(Instant.parse("2026-12-15T23:05:00Z")), Instant.parse("2026-12-15T21:00:00Z"))!!
        assertEquals(LocalTime.of(0, 5), d.clockTime)
    }

    // --- Changement d'heure ---------------------------------------------------------------------

    @Test
    fun `passage a l'heure d'ete le 29 mars 2026 les minutes sont calculees sur les instants`() {
        // 01:00Z : Paris passe de 02:00 (CET) à 03:00 (CEST). Il n'y a pas d'heure locale 02:xx ce jour-là.
        val before = Instant.parse("2026-03-29T00:30:00Z") // 01:30 CET
        val after = Instant.parse("2026-03-29T01:30:00Z") // 03:30 CEST
        val d = presenter.present(dep(after), before)!!
        assertEquals(60, d.minutesAway) // et non 120 : l'heure locale saute
        assertEquals(TimeLabel.Clock(LocalTime.of(3, 30)), d.label)
        val soon = presenter.present(dep(Instant.parse("2026-03-29T01:10:00Z")), before)!!
        assertEquals(TimeLabel.Minutes(40), soon.label)
        assertEquals(LocalTime.of(3, 10), soon.clockTime)
    }

    @Test
    fun `retour a l'heure d'hiver le 25 octobre 2026 l'heure locale 02h30 existe deux fois`() {
        // 00:30Z = 02:30 CEST ; 01:30Z = 02:30 CET (même heure locale, 60 min d'écart réel).
        val first = Instant.parse("2026-10-25T00:30:00Z")
        val second = Instant.parse("2026-10-25T01:30:00Z")
        val d = presenter.present(dep(second), first)!!
        assertEquals(60, d.minutesAway) // et non 0
        assertEquals(TimeLabel.Clock(LocalTime.of(2, 30)), d.label)
        assertEquals(LocalTime.of(2, 30), presenter.present(dep(first), first.minusSeconds(600))!!.clockTime)
        // Écart théorique à cheval sur le changement d'heure : calculé en instants (retard réel de 30 min).
        val late = presenter.present(dep(Instant.parse("2026-10-25T01:10:00Z"), aimed = Instant.parse("2026-10-25T00:40:00Z")), first.minusSeconds(600))!!
        assertEquals(30, late.deviationMinutes)
    }

    // --- Âge de la donnée -------------------------------------------------------------------------

    private fun freshnessAfter(seconds: Long) = DataAge.of(now, now.plusSeconds(seconds)).freshness

    @Test
    fun `seuils d'anciennete 5 minutes et 15 minutes`() {
        assertEquals(Freshness.Fresh, freshnessAfter(0))
        assertEquals(Freshness.Fresh, freshnessAfter(299))
        assertEquals(Freshness.Stale, freshnessAfter(300))
        assertEquals(Freshness.Stale, freshnessAfter(900)) // pile 15 min : pas encore grisé
        assertEquals(Freshness.Outdated, freshnessAfter(901))
        assertEquals(Freshness.Outdated, freshnessAfter(86_400))
    }

    @Test
    fun `age derive les indicateurs d'affichage`() {
        val fresh = DataAge.of(now, now.plusSeconds(120))
        assertEquals(2, fresh.minutes)
        assertFalse(fresh.showClockTimes)
        assertFalse(fresh.dimmed)
        val stale = DataAge.of(now, now.plusSeconds(600))
        assertTrue(stale.showClockTimes)
        assertFalse(stale.dimmed)
        val outdated = DataAge.of(now, now.plusSeconds(1_800))
        assertTrue(outdated.showClockTimes)
        assertTrue(outdated.dimmed)
    }

    @Test
    fun `age negatif horloge de l'appareil en retard ramene a zero`() {
        val age = DataAge.of(now.plusSeconds(120), now)
        assertEquals(Duration.ZERO, age.age)
        assertEquals(Freshness.Fresh, age.freshness)
    }

    // --- Favori : passages, âge, sens suspect ------------------------------------------------------

    private val favorite = Favorite(1, "S1", "L1", "0", "Manège", "1", "Artigues", 0, Instant.EPOCH)

    private fun stop(departures: List<Departure>, responseAgoSeconds: Long = 0, fetchedAgoSeconds: Long = responseAgoSeconds, noResponse: Boolean = false) =
        StopDepartures(
            "S1",
            responseAt = if (noResponse) null else now.minusSeconds(responseAgoSeconds),
            fetchedAt = now.minusSeconds(fetchedAgoSeconds),
            departures = departures,
        )

    @Test
    fun `favori filtre sur ligne et direction et limite le nombre de passages`() {
        val deps = listOf(
            dep(inSeconds(60), journey = "ok1"),
            dep(inSeconds(120), journey = "autre-sens", direction = "1"),
            dep(inSeconds(180), journey = "autre-ligne", line = "L2"),
            dep(inSeconds(240), journey = "ok2"),
            dep(inSeconds(300), journey = "ok3"),
            dep(inSeconds(360), journey = "ok4"),
        )
        val result = presenter.presentFavorite(favorite, stop(deps), now, limit = 3)
        assertTrue(result.hasData)
        assertEquals(listOf("ok1", "ok2", "ok3"), result.departures.map { it.journeyRef })
        assertNull(result.emptyReason)
        assertFalse(result.directionSuspect)
    }

    @Test
    fun `arret jamais actualise`() {
        assertEquals(FavoriteDepartures.NoData, presenter.presentFavorite(favorite, null, now, 3))
        assertFalse(FavoriteDepartures.NoData.hasData)
    }

    @Test
    fun `aucun passage prevu la nuit n'est pas une erreur ni un sens suspect`() {
        val result = presenter.presentFavorite(favorite, stop(emptyList()), now, 3)
        assertTrue(result.hasData)
        assertEquals(EmptyReason.NoDeparture, result.emptyReason)
        assertFalse(result.directionSuspect)
        // Seules d'autres lignes passent : toujours pas de signalement pour notre ligne.
        val otherLine = presenter.presentFavorite(favorite, stop(listOf(dep(inSeconds(60), line = "L2"))), now, 3)
        assertEquals(EmptyReason.NoDeparture, otherLine.emptyReason)
        assertFalse(otherLine.directionSuspect)
    }

    @Test
    fun `tous les passages en cache sont echus donnee perimee et non fin de service`() {
        val result = presenter.presentFavorite(favorite, stop(listOf(dep(inSeconds(-30))), responseAgoSeconds = 3_600), now, 3)
        assertEquals(EmptyReason.OutOfDate, result.emptyReason)
        assertTrue(result.age!!.dimmed)
    }

    @Test
    fun `age et mode heures selon le ResponseTimestamp`() {
        val deps = listOf(dep(inSeconds(240)))
        val fresh = presenter.presentFavorite(favorite, stop(deps, responseAgoSeconds = 100), now, 3)
        assertEquals(TimeLabel.Minutes(4), fresh.departures.single().label)
        val stale = presenter.presentFavorite(favorite, stop(deps, responseAgoSeconds = 360), now, 3)
        assertEquals(TimeLabel.Clock(LocalTime.of(13, 4)), stale.departures.single().label)
        assertEquals(Freshness.Stale, stale.age!!.freshness)
        val outdated = presenter.presentFavorite(favorite, stop(deps, responseAgoSeconds = 1_000), now, 3)
        assertEquals(Freshness.Outdated, outdated.age!!.freshness)
    }

    @Test
    fun `sans ResponseTimestamp l'age se calcule depuis la reception`() {
        val result = presenter.presentFavorite(favorite, stop(listOf(dep(inSeconds(240))), fetchedAgoSeconds = 400, noResponse = true), now, 3)
        assertEquals(Freshness.Stale, result.age!!.freshness)
        assertNotNull(presenter.ageOf(stop(emptyList()), now))
        assertNull(presenter.ageOf(null, now))
    }

    @Test
    fun `cache vide apres purge sur une vieille donnee n'est pas un service termine`() {
        // Les passages échus ont été purgés : il ne reste rien pour la ligne. Donnée de 20 min : « données trop anciennes ».
        val old = presenter.presentFavorite(favorite, stop(emptyList(), responseAgoSeconds = 20 * 60), now, 3)
        assertEquals(EmptyReason.OutOfDate, old.emptyReason)
        assertTrue(old.age!!.dimmed)
        // Entre 5 et 15 min : toujours pas « aucun passage prévu ».
        assertEquals(EmptyReason.OutOfDate, presenter.presentFavorite(favorite, stop(emptyList(), responseAgoSeconds = 6 * 60), now, 3).emptyReason)
        // Donnée fraîche et vide : fin de service.
        assertEquals(EmptyReason.NoDeparture, presenter.presentFavorite(favorite, stop(emptyList(), responseAgoSeconds = 299), now, 3).emptyReason)
    }

    @Test
    fun `age robuste a la derive d'horloge`() {
        val fetched = now
        // Reçu à `now` : âge = max(maintenant − serveur, maintenant − réception).
        assertEquals(Duration.ofSeconds(30), DataAge.of(fetched.minusSeconds(30), fetched, now).age)
        assertEquals(Duration.ofSeconds(100), DataAge.of(fetched.plusSeconds(30), fetched, now.plusSeconds(100)).age)
        assertEquals(Freshness.Fresh, DataAge.of(fetched.minusSeconds(60), fetched, now).freshness) // 60 s : toléré
        // Téléphone en avance de 2 min (serveur « dans le passé » de 120 s) : jamais de compte à rebours.
        val ahead = DataAge.of(fetched.minusSeconds(120), fetched, now)
        assertEquals(Freshness.Stale, ahead.freshness)
        assertTrue(ahead.showClockTimes)
        // Téléphone en retard de 2 min (serveur « dans le futur ») : même traitement, âge ramené à zéro côté serveur.
        val behind = DataAge.of(fetched.plusSeconds(120), fetched, now)
        assertEquals(Freshness.Stale, behind.freshness)
        assertEquals(Duration.ZERO, behind.age)
        // Une dérive ne rend pas une donnée très ancienne plus jeune ni ne l'empêche d'être grisée.
        assertEquals(Freshness.Outdated, DataAge.of(fetched.plusSeconds(120), fetched, now.plusSeconds(1_200)).freshness)
        // Sans horodatage serveur : réception seule.
        assertEquals(Freshness.Fresh, DataAge.of(null, fetched, now.plusSeconds(10)).freshness)
    }

    @Test
    fun `derive d'horloge sur un favori affiche des heures et non des minutes`() {
        val deps = listOf(dep(inSeconds(240)))
        val ahead = StopDepartures("S1", responseAt = now.minusSeconds(150), fetchedAt = now, departures = deps)
        val shown = presenter.presentFavorite(favorite, ahead, now, 3).departures.single()
        assertEquals(TimeLabel.Clock(LocalTime.of(13, 4)), shown.label)
        val normal = StopDepartures("S1", responseAt = now.minusSeconds(3), fetchedAt = now, departures = deps)
        assertEquals(TimeLabel.Minutes(4), presenter.presentFavorite(favorite, normal, now, 3).departures.single().label)
    }

    // --- Sens suspect --------------------------------------------------------------------------------

    @Test
    fun `sens suspect si la ligne passe mais seulement dans l'autre direction`() {
        val cached = listOf(dep(inSeconds(60), direction = "1"), dep(inSeconds(600), direction = "1"))
        assertTrue(isDirectionSuspect(favorite, cached))
        val result = presenter.presentFavorite(favorite, stop(cached), now, 3)
        assertTrue(result.directionSuspect)
        assertEquals(EmptyReason.NoDeparture, result.emptyReason)
    }

    @Test
    fun `pas de sens suspect si la direction du favori apparait, meme avec l'autre`() {
        assertFalse(isDirectionSuspect(favorite, listOf(dep(inSeconds(60), direction = "0"), dep(inSeconds(90), direction = "1"))))
        assertFalse(isDirectionSuspect(favorite, listOf(dep(inSeconds(60), direction = "0"))))
    }

    @Test
    fun `pas de sens suspect sans passage pour la ligne`() {
        assertFalse(isDirectionSuspect(favorite, emptyList()))
        assertFalse(isDirectionSuspect(favorite, listOf(dep(inSeconds(60), line = "L2", direction = "1"))))
    }

    @Test
    fun `le sens suspect tient compte des passages deja echus du cache`() {
        // Calcul sur le contenu du cache, indépendant de l'heure : stable d'un rafraîchissement d'affichage à l'autre.
        assertTrue(isDirectionSuspect(favorite, listOf(dep(inSeconds(-60), direction = "1"))))
    }
}
