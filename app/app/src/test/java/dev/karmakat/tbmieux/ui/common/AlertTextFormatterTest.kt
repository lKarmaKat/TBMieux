package dev.karmakat.tbmieux.ui.common

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.AlertChannel
import dev.karmakat.tbmieux.domain.AlertLevel
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.FavoriteDepartures
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Textes français des messages et accessibilité (TalkBack) : libellés, dates, description du favori. */
@RunWith(RobolectricTestRunner::class)
class AlertTextFormatterTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources
    private val formatter = AlertTextFormatter(resources)
    private val departureFormatter = DepartureTextFormatter(resources)
    private val now = Instant.parse("2026-12-15T12:00:00Z")
    private val favorite = Favorite(1, "S1", "L1", "0", "Manège", "1", "Artigues Blancherie", 0, Instant.EPOCH)

    private fun alert(
        channel: AlertChannel = AlertChannel.Perturbation,
        short: String? = "Déviation secteur Paludate",
        long: String? = "Détail",
        validUntil: Instant? = Instant.parse("2026-12-31T22:59:00Z"),
    ) = Alert("m", 1, channel, "L1", short, long, validUntil)

    @Test
    fun `lignes d'un message - trois codes au plus puis le reste, texte et lecture vocale`() {
        assertEquals("Lignes : 1, 7", formatter.linesText(listOf("1", "7")))
        assertEquals("Lignes : 1, 7, 460", formatter.linesText(listOf("1", "7", "460")))
        assertEquals("Lignes : 1, 7, 460 (+60)", formatter.linesText(listOf("1", "7", "460") + (1..60).map { "x$it" }))
        assertEquals("Lignes 1, 7", formatter.linesSpoken(listOf("1", "7")))
        assertEquals("Lignes 1, 7, 460 et 1 autre ligne", formatter.linesSpoken(listOf("1", "7", "460", "9")))
        assertEquals("Lignes 1, 7, 460 et 60 autres lignes", formatter.linesSpoken(listOf("1", "7", "460") + (1..60).map { "x$it" }))
    }

    @Test
    fun `libelles de canal - texte et pas seulement la couleur`() {
        assertEquals("Perturbation", formatter.channelLabel(AlertChannel.Perturbation))
        assertEquals("Information", formatter.channelLabel(AlertChannel.Information))
    }

    @Test
    fun `fin de validite - jusqu'au jour et mois, en heure de Paris, annee ajoutee si differente`() {
        assertEquals("jusqu'au 31/12", formatter.validUntil(alert(), now)) // 31/12 23:59 à Paris
        assertEquals("jusqu'au 01/01/2027", formatter.validUntil(alert(validUntil = Instant.parse("2027-01-01T04:00:00Z")), now))
        // 22:59 UTC le 30/12 = 23:59 à Paris le 30/12 ; 23:30 UTC le 30/12 = 00:30 le 31/12 à Paris.
        assertEquals("jusqu'au 31/12", formatter.validUntil(alert(validUntil = Instant.parse("2026-12-30T23:30:00Z")), now))
        assertNull(formatter.validUntil(alert(validUntil = null), now))
    }

    @Test
    fun `description vocale d'un message`() {
        assertEquals("Perturbation, Déviation secteur Paludate, jusqu'au 31/12", formatter.description(alert(), now))
        assertEquals("Information, Déviation secteur Paludate", formatter.description(alert(AlertChannel.Information, validUntil = null), now))
    }

    @Test
    fun `titre de repli - debut du texte long, puis texte neutre`() {
        assertEquals("Première ligne", formatter.title(alert(short = null, long = "Première ligne\nSuite")))
        assertEquals("Aucun texte fourni pour ce message.", formatter.title(alert(short = null, long = null)))
    }

    @Test
    fun `description TalkBack du favori - perturbation en cours, information en cours`() {
        val none = FavoriteDepartures.NoData
        assertEquals(
            "Ligne 1, Manège, direction Artigues Blancherie, perturbation en cours, passages non chargés",
            departureFormatter.favoriteDescription(favorite, none, AlertLevel.Perturbation),
        )
        assertEquals(
            "Ligne 1, Manège, direction Artigues Blancherie, information en cours, passages non chargés",
            departureFormatter.favoriteDescription(favorite, none, AlertLevel.Information),
        )
        assertEquals(
            "Ligne 1, Manège, direction Artigues Blancherie, passages non chargés",
            departureFormatter.favoriteDescription(favorite, none),
        )
    }

    @Test
    fun `description de l'action Perturbations avec compteur (pluriel)`() {
        assertEquals("Perturbations", formatter.actionDescription(0))
        assertEquals("Perturbations, 1 en cours sur vos lignes", formatter.actionDescription(1))
        assertEquals("Perturbations, 3 en cours sur vos lignes", formatter.actionDescription(3))
    }

    @Test
    fun `indicateur - description vocale seulement quand il y a un message`() {
        assertNull(formatter.levelSpoken(AlertLevel.None))
        assertEquals("perturbation en cours", formatter.levelSpoken(AlertLevel.Perturbation))
        assertEquals("information en cours", formatter.levelSpoken(AlertLevel.Information))
    }

    @Test
    fun `age des messages - texte, lecture vocale et rien-a-signaler perime`() {
        val age = dev.karmakat.tbmieux.domain.DataAge.of(now.minusSeconds(20 * 60), now)
        assertEquals("Messages mis à jour il y a 20 min", formatter.messagesUpdated(age))
        assertEquals("messages, mis à jour il y a 20 minutes", formatter.messagesUpdatedSpoken(age))
        assertEquals("Aucune perturbation connue (dernière mise à jour il y a 20 min).", formatter.noneKnownStale(age))
    }

    @Test
    fun `bouton de detail - libelle avec le titre et etat replie ou deplie`() {
        assertEquals("Voir le détail : Déviation secteur Paludate", formatter.showDetailsLabel(alert()))
        assertEquals("Masquer le détail : Déviation secteur Paludate", formatter.hideDetailsLabel(alert()))
        assertEquals("replié", formatter.expandedState(false))
        assertEquals("déplié", formatter.expandedState(true))
    }
}
