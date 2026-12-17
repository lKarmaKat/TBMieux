package dev.karmakat.tbmieux.widget

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.domain.DataAge
import dev.karmakat.tbmieux.domain.AlertLevel
import dev.karmakat.tbmieux.domain.TimeLabel
import dev.karmakat.tbmieux.domain.WidgetState
import dev.karmakat.tbmieux.widget.WidgetTestData.data
import dev.karmakat.tbmieux.widget.WidgetTestData.favorite
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Textes et descriptions TalkBack du widget (français, `strings.xml`). */
@RunWith(RobolectricTestRunner::class)
class WidgetUiModelFactoryTest {

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources
    private val factory = WidgetUiModelFactory(resources)

    private fun model(state: WidgetState, refreshing: Boolean = false) = factory.create(7, state, refreshing)

    @Test
    fun `donnee fraiche - minutes, mise a jour discrete, description complete`() {
        val m = model(data(ageSeconds = 30, inMinutes = 4))
        assertEquals("1", m.lineCode)
        assertEquals("Manège", m.stopName)
        assertEquals("4 min", m.primaryText)
        assertEquals("màj 12:59", m.updatedText)
        assertFalse(m.updatedRequired)
        assertFalse(m.dimmed)
        assertEquals("Ligne 1, Manège, direction ARTIGUES BLANCHERIE, prochain passage dans 4 minutes", m.bodyDescription)
        assertEquals(WidgetTarget.Favorite(42), m.target)
        assertEquals("Actualiser", m.refreshDescription)
    }

    @Test
    fun `donnee de plus de 5 min - heure de passage et mention maj obligatoire`() {
        val m = model(data(ageSeconds = 360, inMinutes = 8))
        assertEquals("13:08", m.primaryText)
        assertEquals("màj 12:54", m.updatedText)
        assertTrue(m.updatedRequired)
        assertFalse(m.dimmed)
        assertEquals(
            "Ligne 1, Manège, direction ARTIGUES BLANCHERIE, prochain passage à 13:08, données mises à jour à 12:54",
            m.bodyDescription,
        )
    }

    @Test
    fun `donnee de plus de 15 min - grise`() {
        val m = model(data(ageSeconds = 1000, inMinutes = 8))
        assertTrue(m.dimmed)
        assertTrue(m.updatedRequired)
        assertEquals("13:08", m.primaryText)
        assertFalse(m.primaryTheoretical)
    }

    @Test
    fun `horaire theorique seul - icone pas de suivi et description sans temps reel`() {
        val m = model(data(inMinutes = 8, realTime = false, showClockTimes = true))
        assertEquals("13:08", m.primaryText)
        assertTrue(m.primaryTheoretical)
        assertTrue(m.bodyDescription.contains("horaire théorique, sans temps réel"))
    }

    @Test
    fun `a l'approche - icone bus et chevrons, y compris pour un bus tres en retard`() {
        val base = data(inMinutes = 1, late = 30)
        val approaching = base.copy(nextDepartures = base.nextDepartures.map { it.copy(label = TimeLabel.Approaching, minutesAway = 0) })
        val m = model(approaching)
        assertEquals("À l'approche", m.primaryText)
        assertTrue(m.primaryApproaching)
        assertFalse(m.primaryTheoretical)
        assertTrue(m.bodyDescription.contains("à l'approche"))
        assertFalse(model(data(inMinutes = 4)).primaryApproaching)
    }

    @Test
    fun `retard - icone retard sur l'heure estimee, absente sans retard`() {
        val m = model(data(inMinutes = 10, late = 4))
        assertTrue(m.primaryLate)
        assertEquals(listOf(true), factory.createList(7, listOf(data(inMinutes = 10, late = 4)), false).rows.single().late.take(1))
        assertFalse(model(data(inMinutes = 10)).primaryLate)
    }

    @Test
    fun `retard annonce a l'oral`() {
        val m = model(data(inMinutes = 10, late = 2))
        assertEquals("10 min", m.primaryText)
        assertTrue(m.bodyDescription.endsWith("dans 10 minutes, 2 minutes de retard"))
    }

    @Test
    fun `perturbation et information - libelle de l'icone et description`() {
        val warn = model(data(alert = AlertLevel.Perturbation))
        assertEquals("Perturbation", warn.alertLabel)
        assertTrue(warn.bodyDescription.contains("perturbation en cours"))
        val info = model(data(alert = AlertLevel.Information))
        assertEquals("Information", info.alertLabel)
        assertTrue(info.bodyDescription.contains("information en cours"))
        assertNull(model(data()).alertLabel)
    }

    @Test
    fun `aucun passage prevu sur donnee fraiche`() {
        val m = model(WidgetState.NoDeparture(favorite(), LocalTime.of(12, 59), DataAge.of(WidgetTestData.now.minusSeconds(60), WidgetTestData.now)))
        assertEquals("Aucun passage prévu", m.primaryText)
        assertFalse(m.isDeparture)
        assertEquals(WidgetTarget.Favorite(42), m.target)
        assertTrue(m.bodyDescription.endsWith("aucun passage prévu"))
    }

    @Test
    fun `donnees trop anciennes - grise`() {
        val m = model(WidgetState.OutOfDate(favorite(), LocalTime.of(12, 40)))
        // Plus de « Données anciennes » : même message qu'une donnée fraîche, avec « màj » obligatoire et le grisé.
        assertEquals("Aucun passage prévu", m.primaryText)
        assertEquals("màj 12:40", m.updatedText)
        assertTrue(m.updatedRequired)
        assertTrue(m.dimmed)
        assertTrue(m.bodyDescription.endsWith("données mises à jour à 12:40"))
    }

    @Test
    fun `arret jamais charge`() {
        val m = model(WidgetState.NotLoaded(favorite()))
        assertEquals("Non chargé", m.primaryText)
        assertNull(m.updatedText)
        assertTrue(m.bodyDescription.endsWith("passages non chargés"))
    }

    @Test
    fun `donnees indisponibles - message dedie, distinct de non charge et de aucun passage`() {
        val m = model(WidgetState.Unavailable(favorite()))
        assertEquals("Données indisponibles", m.primaryText)
        assertNull(m.updatedText)
        assertTrue(m.bodyDescription.endsWith("données indisponibles"))
        val row = factory.createList(7, listOf(WidgetState.Unavailable(favorite())), false).rows.single()
        assertEquals("Données indisponibles", row.message)
    }

    @Test
    fun `favori obsolete - supprime du reseau, ouvre toujours son detail`() {
        val m = model(WidgetState.Obsolete(favorite()))
        assertEquals("Supprimé du réseau", m.primaryText)
        assertTrue(m.bodyDescription.endsWith("arrêt ou ligne supprimé du réseau"))
        assertEquals(WidgetTarget.Favorite(42), m.target)
        val row = factory.createList(7, listOf(WidgetState.Obsolete(favorite())), false).rows.single()
        assertEquals("Supprimé du réseau", row.message)
        assertTrue(row.dimmed)
    }

    @Test
    fun `aucun favori - invite a configurer et ouvre la configuration`() {
        val m = model(WidgetState.Empty)
        assertEquals("Aucun favori — touchez pour configurer", m.primaryText)
        assertNull(m.lineCode)
        assertNull(m.stopName)
        assertEquals(WidgetTarget.Configure, m.target)
        assertEquals(7, m.appWidgetId)
        assertEquals("Aucun favori. Touchez pour configurer le widget.", m.bodyDescription)
    }

    @Test
    fun `actualisation en cours - bouton et description`() {
        val m = model(data(), refreshing = true)
        assertTrue(m.refreshing)
        assertEquals("Actualisation en cours", m.refreshDescription)
        assertTrue(m.bodyDescription.endsWith("Actualisation en cours"))
        assertFalse(model(data()).refreshing)
    }
}
