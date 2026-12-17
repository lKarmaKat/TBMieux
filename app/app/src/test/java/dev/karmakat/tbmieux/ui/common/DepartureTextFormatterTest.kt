package dev.karmakat.tbmieux.ui.common

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.domain.DataAge
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DeparturePresenter
import dev.karmakat.tbmieux.domain.EmptyReason
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.FavoriteDepartures
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.RefreshProblem
import dev.karmakat.tbmieux.domain.StopDepartures
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Textes français des passages (strings.xml) : description vocale, libellés courts, âge. */
@RunWith(RobolectricTestRunner::class)
class DepartureTextFormatterTest {
    private val formatter = DepartureTextFormatter(ApplicationProvider.getApplicationContext<Context>().resources)
    private val presenter = DeparturePresenter()
    private val now = Instant.parse("2026-12-15T12:00:00Z") // 13:00 à Paris
    private val favorite = Favorite(1, "S1", "L1", "0", "Manège", "1", "Artigues Blancherie", 0, Instant.EPOCH)
    private val prefix = "Ligne 1, Manège, direction Artigues Blancherie"

    private fun dep(seconds: Long, aimedOffset: Long = 0, expected: Boolean = true, direction: String = "0") = Departure(
        "L1", direction, "Dir", "J$seconds$direction",
        expectedAt = if (expected) now.plusSeconds(seconds) else null,
        aimedAt = now.plusSeconds(seconds - aimedOffset),
    )

    private fun present(vararg deps: Departure, ageSeconds: Long = 10): FavoriteDepartures =
        presenter.presentFavorite(favorite, StopDepartures("S1", now.minusSeconds(ageSeconds), now, deps.toList()), now, 3)

    private fun describe(d: FavoriteDepartures) = formatter.favoriteDescription(favorite, d)

    @Test
    fun `description vocale d'un favori`() {
        assertEquals(
            "$prefix, prochain passage dans 4 minutes, puis 12 minutes",
            describe(present(dep(4 * 60 + 10), dep(12 * 60 + 5))),
        )
    }

    @Test
    fun `singulier, a l'approche, heure, retard et avance`() {
        assertEquals("$prefix, prochain passage dans 1 minute", describe(present(dep(70))))
        assertEquals("$prefix, prochain passage à l'approche, puis 1 minute", describe(present(dep(30), dep(90))))
        assertEquals("$prefix, prochain passage dans 5 minutes, 2 minutes de retard", describe(present(dep(5 * 60, aimedOffset = 120))))
        assertEquals("$prefix, prochain passage dans 5 minutes, 1 minute d'avance", describe(present(dep(5 * 60, aimedOffset = -60))))
        assertEquals("$prefix, prochain passage à 14:30", describe(present(dep(90 * 60 + 5))))
    }

    @Test
    fun `seul a l'approche porte l'icone bus et chevrons`() {
        val shown = present(dep(30), dep(4 * 60 + 5), dep(92 * 60)).departures
        assertEquals(listOf(true, false, false), shown.map(formatter::isApproaching))
    }

    @Test
    fun `libelles courts`() {
        fun shorts(d: FavoriteDepartures) = d.departures.map(formatter::short)
        assertEquals(listOf("À l'approche", "4 min", "14:32"), shorts(present(dep(30), dep(4 * 60 + 5), dep(92 * 60))))
        // Plus de « ~ » : l'icône « pas de suivi » est portée par isTheoretical.
        assertEquals(listOf("13:04"), shorts(present(dep(4 * 60, expected = false))))
        assertEquals(listOf(true), present(dep(4 * 60, expected = false)).departures.map(formatter::isTheoretical))
        assertEquals(listOf(false, false, false), present(dep(30), dep(4 * 60 + 5), dep(92 * 60)).departures.map(formatter::isTheoretical))
        assertEquals("+2 min", formatter.deviation(2))
        assertEquals("−1 min", formatter.deviation(-1))
        assertEquals("2 min de retard", formatter.deviationLong(2))
        assertEquals("1 min d'avance", formatter.deviationLong(-1))
    }

    @Test
    fun `horaire theorique jamais presente comme du temps reel`() {
        assertEquals(
            "$prefix, prochain passage à 13:04 selon l'horaire théorique, sans temps réel",
            describe(present(dep(4 * 60, expected = false))),
        )
    }

    @Test
    fun `aucun passage, donnees absentes ou perimees, sens a verifier`() {
        assertEquals("$prefix, aucun passage prévu", describe(present()))
        assertEquals("Aucun passage prévu", formatter.emptyText(present()))
        assertEquals("$prefix, passages non chargés", describe(FavoriteDepartures.NoData))
        assertEquals("Passages non chargés", formatter.emptyText(FavoriteDepartures.NoData))
        val outOfDate = present(dep(-30), ageSeconds = 3_600)
        assertEquals(EmptyReason.OutOfDate, outOfDate.emptyReason)
        assertEquals("$prefix, données trop anciennes, données mises à jour il y a 1 h", describe(outOfDate))
        assertEquals("$prefix, aucun passage prévu, sens à vérifier", describe(present(dep(60, direction = "1"))))
    }

    @Test
    fun `age de la donnee`() {
        fun age(seconds: Long) = DataAge.of(now, now.plusSeconds(seconds))
        assertEquals("à l'instant", formatter.age(age(59)))
        assertEquals("il y a 1 min", formatter.age(age(60)))
        assertEquals("il y a 2 min", formatter.age(age(150)))
        assertEquals("il y a 59 min", formatter.age(age(3_599)))
        assertEquals("il y a 1 h", formatter.age(age(3_600)))
        assertEquals("il y a 3 h", formatter.age(age(3 * 3_600 + 1_000)))
        assertEquals("màj il y a 2 min", formatter.updated(age(150)))
    }

    @Test
    fun `lecture vocale de la mise a jour sans abreviation`() {
        fun age(seconds: Long) = DataAge.of(now, now.plusSeconds(seconds))
        assertEquals("mis à jour à l'instant", formatter.updatedSpoken(age(10)))
        assertEquals("mis à jour il y a 1 minute", formatter.updatedSpoken(age(60)))
        assertEquals("mis à jour il y a 2 minutes", formatter.updatedSpoken(age(150)))
        assertEquals("mis à jour il y a 1 heure", formatter.updatedSpoken(age(3_600)))
        assertEquals("mis à jour il y a 3 heures", formatter.updatedSpoken(age(3 * 3_600)))
    }

    @Test
    fun `bandeau d'erreur commun a la liste et au detail`() {
        val age = DataAge.of(now, now.plusSeconds(420))
        val network = RefreshProblem(RefreshFailure.Network, partial = false)
        assertEquals("Pas de connexion : actualisation impossible. Dernières données conservées (il y a 7 min).", formatter.refreshProblem(network, age))
        assertEquals("Pas de connexion : actualisation impossible.", formatter.refreshProblem(network, null))
        val server = RefreshProblem(RefreshFailure.Server, partial = false)
        assertEquals("Actualisation impossible pour le moment. Dernières données conservées (il y a 7 min).", formatter.refreshProblem(server, age))
        assertEquals("Actualisation impossible pour le moment.", formatter.refreshProblem(server, null))
        assertEquals(
            "Certains arrêts n'ont pas pu être actualisés ; leurs dernières données sont conservées.",
            formatter.refreshProblem(RefreshProblem(RefreshFailure.Server, partial = true), age),
        )
    }
}
