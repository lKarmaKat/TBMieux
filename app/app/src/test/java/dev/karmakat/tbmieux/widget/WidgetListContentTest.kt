package dev.karmakat.tbmieux.widget

import android.content.Context
import androidx.compose.ui.unit.DpSize
import androidx.glance.appwidget.testing.unit.GlanceAppWidgetUnitTest
import androidx.glance.appwidget.testing.unit.hasRunCallbackClickAction
import androidx.glance.appwidget.testing.unit.hasStartActivityClickAction
import androidx.glance.appwidget.testing.unit.isIndeterminateCircularProgressIndicator
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasContentDescription
import androidx.glance.testing.unit.hasText
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.domain.AlertLevel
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

/**
 * Formats moyen et grand : textes de la liste (deux passages par favori), en-tête, indicateurs, descriptions TalkBack et
 * cibles de chaque clic (ligne vers E3 du bon favori, en-tête vers E1, bouton d'actualisation). Le rendu visuel réel
 * (défilement, découpe) n'est pas vérifié ici : il faut un appareil.
 */
@RunWith(RobolectricTestRunner::class)
class WidgetListContentTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val factory = WidgetUiModelFactory(context.resources)

    private val manege = data(ageSeconds = 30, inMinutes = 4, thenInMinutes = 12)
    private val quinconces = data(
        ageSeconds = 30, inMinutes = 7,
        favorite = favorite(id = 43, line = "7", stop = "Quinconces", direction = "LE HAILLAN"),
    )
    private val lineA = data(
        ageSeconds = 30, inMinutes = 2, alert = AlertLevel.Perturbation,
        favorite = favorite(AlertLevel.Perturbation, id = 44, line = "A", stop = "Gare", direction = "MÉRIGNAC"),
    )

    private fun models(vararg states: WidgetState, refreshing: Boolean = false) = factory.createModels(7, states.toList(), refreshing)

    private fun render(models: WidgetModels, size: DpSize, check: GlanceAppWidgetUnitTest.() -> Unit) = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(size)
        provideComposable { WidgetContent(models) }
        check()
    }

    // --- Choix de la présentation selon la taille ---------------------------------------------------------------------

    @Test
    fun `la variante suit la taille donnee par Glance`() {
        assertEquals(WidgetVariant.Compact, WidgetSizes.variantOf(WidgetSizes.CompactNarrow))
        assertEquals(WidgetVariant.Compact, WidgetSizes.variantOf(WidgetSizes.CompactWide))
        assertEquals(WidgetVariant.Medium, WidgetSizes.variantOf(WidgetSizes.Medium))
        assertEquals(WidgetVariant.Large, WidgetSizes.variantOf(WidgetSizes.Large))
        assertTrue(WidgetSizes.ALL.containsAll(listOf(WidgetSizes.CompactNarrow, WidgetSizes.CompactWide, WidgetSizes.Medium, WidgetSizes.Large)))
    }

    @Test
    fun `compact - un seul favori (le premier), meme si le widget en a plusieurs`() = render(models(manege, quinconces), WidgetSizes.CompactWide) {
        onNode(hasText("Manège")).assertExists()
        onNode(hasText("Quinconces")).assertDoesNotExist()
    }

    @Test
    fun `moyen - tous les favoris, deux passages chacun, direction et heure de mise a jour`() =
        render(models(manege, quinconces), WidgetSizes.Medium) {
            onNode(hasText("Manège")).assertExists()
            onNode(hasText(" ➜ ARTIGUES BLANCHERIE")).assertExists()
            // Les minutes sont des textes nus (« 4 », « 12 ») suivis d'un « min » unique : la recherche par sous-chaîne est ambiguë, on vérifie le modèle.
            assertEquals(listOf("4 min", "12 min"), models(manege, quinconces).list.rows[0].passages)
            onAllNodes(hasText(" min")).assertCountEquals(2)
            onNode(hasText("Quinconces")).assertExists()
            onNode(hasText(" ➜ LE HAILLAN")).assertExists()
            onNode(hasText("màj 12:59")).assertExists()
        }

    @Test
    fun `horaire theorique - heure sans tilde dans la liste, signalee par le modele (icone pas de suivi)`() {
        val theoretical = data(ageSeconds = 30, inMinutes = 8, realTime = false, showClockTimes = true)
        val m = models(theoretical, manege)
        assertEquals(listOf("13:08"), m.list.rows[0].passages)
        assertEquals(listOf(true), m.list.rows[0].theoretical)
        assertEquals(listOf(false, false), m.list.rows[1].theoretical)
        assertTrue(m.list.rows[0].description.contains("selon l'horaire théorique, sans temps réel"))
        render(m, WidgetSizes.Medium) { onNode(hasText("13:08")).assertExists() }
    }

    @Test
    fun `cibles tactiles des widgets d'au moins 48 dp`() {
        assertTrue(RowHeight >= MinTouchTarget)
    }

    @Test
    fun `grand - meme contenu avec le titre de l'application`() = render(models(manege, quinconces), WidgetSizes.Large) {
        onNode(hasText("TBMieux")).assertExists()
        onNode(hasText("Manège")).assertExists()
        onAllNodes(hasText(" min")).assertCountEquals(2)
        onNode(hasText("Quinconces")).assertExists()
    }

    @Test
    fun `moyen - le titre de l'application est reserve au grand format`() = render(models(manege), WidgetSizes.Medium) {
        onNode(hasText("TBMieux")).assertDoesNotExist()
    }

    @Test
    fun `moyen sans favori - message de configuration (mise en page compacte)`() = render(models(WidgetState.Empty), WidgetSizes.Medium) {
        onNode(hasText("Aucun favori — touchez pour configurer")).assertExists()
    }

    // --- Règles d'ancienneté dans la liste ----------------------------------------------------------------------------

    @Test
    fun `donnee de plus de 5 min - heures, aucun compte a rebours perime, mise a jour de la plus ancienne`() {
        val old = data(ageSeconds = 360, inMinutes = 8, thenInMinutes = 15)
        val fresh = quinconces
        render(models(old, fresh), WidgetSizes.Medium) {
            onNode(hasText("13:08")).assertExists()
            onNode(hasText("13:15")).assertExists()
            assertEquals(listOf("13:08", "13:15"), models(old, fresh).list.rows[0].passages)
            onNode(hasText("màj 12:54")).assertExists()
        }
    }

    @Test
    fun `donnee de plus de 15 min - ligne grisee`() {
        val m = models(data(ageSeconds = 1000, inMinutes = 8))
        assertTrue(m.list.rows.single().dimmed)
        assertFalse(models(manege).list.rows.single().dimmed)
    }

    @Test
    fun `messages par favori - aucun passage, non charge, donnees anciennes`() {
        val noDeparture = WidgetState.NoDeparture(favorite(id = 1), LocalTime.of(12, 59), manege.age)
        val notLoaded = WidgetState.NotLoaded(favorite(id = 2, stop = "Gare"))
        val outOfDate = WidgetState.OutOfDate(favorite(id = 3, stop = "Pessac"), LocalTime.of(12, 40))
        val m = models(noDeparture, notLoaded, outOfDate).list
        assertEquals(listOf("Aucun passage prévu", "Non chargé", "Données anciennes"), m.rows.map { it.message })
        assertTrue(m.rows.all { it.passages.isEmpty() })
        assertEquals("màj 12:40", m.updatedText)
        render(models(noDeparture, notLoaded, outOfDate), WidgetSizes.Large) {
            onNode(hasText("Aucun passage prévu")).assertExists()
            onNode(hasText("Non chargé")).assertExists()
        }
    }

    @Test
    fun `aucun favori charge - pas d'heure de mise a jour inventee`() {
        val m = models(WidgetState.NotLoaded(favorite())).list
        assertNull(m.updatedText)
        assertNull(m.updatedSpoken)
        render(models(WidgetState.NotLoaded(favorite())), WidgetSizes.Medium) {
            onNode(hasText("màj")).assertDoesNotExist()
        }
    }

    // --- Accessibilité : une description par ligne, pas de doublon ----------------------------------------------------

    @Test
    fun `chaque ligne a une description complete avec ses deux passages et son niveau d'alerte`() {
        val rows = models(manege, lineA).list.rows
        assertEquals("Ligne 1, Manège, direction ARTIGUES BLANCHERIE, prochain passage dans 4 minutes, puis 12 minutes", rows[0].description)
        assertEquals("Ligne A, Gare, direction MÉRIGNAC, perturbation en cours, prochain passage dans 2 minutes", rows[1].description)
    }

    @Test
    fun `description des donnees de plus de 5 min - heure et mise a jour dites une fois`() {
        val row = models(data(ageSeconds = 360, inMinutes = 8)).list.rows.single()
        assertEquals(
            "Ligne 1, Manège, direction ARTIGUES BLANCHERIE, prochain passage à 13:08, données mises à jour à 12:54",
            row.description,
        )
    }

    @Test
    fun `l'icone d'alerte n'a pas de description propre (lue une seule fois par la ligne)`() {
        val m = models(lineA)
        render(m, WidgetSizes.Medium) {
            onNode(hasContentDescription("Perturbation")).assertDoesNotExist()
            onNode(hasContentDescription(m.list.rows.single().description)).assertExists()
        }
        assertTrue(m.list.rows.single().description.contains("perturbation en cours"))
    }

    @Test
    fun `en-tete - description unique, ouvrir l'application et mise a jour vocale`() {
        val m = models(manege)
        assertEquals("Ouvrir TBMieux, données mises à jour à 12:59", m.list.headerDescription)
        render(m, WidgetSizes.Medium) { onNode(hasContentDescription(m.list.headerDescription)).assertExists() }
    }

    // --- Liens clic vers effet -----------------------------------------------------------------------------------------

    @Test
    fun `chaque ligne ouvre E3 de SON favori`() {
        val m = models(manege, quinconces, lineA)
        render(m, WidgetSizes.Large) {
            m.list.rows.forEach { row ->
                onNode(
                    hasContentDescription(row.description) and
                        hasStartActivityClickAction(WidgetIntents.openFavorite(context, row.favoriteId)),
                ).assertExists()
            }
            // et pas celui d'un autre : la ligne du Manège (42) n'ouvre pas le favori 43
            onNode(
                hasContentDescription(m.list.rows[0].description) and
                    hasStartActivityClickAction(WidgetIntents.openFavorite(context, 43)),
            ).assertDoesNotExist()
        }
    }

    @Test
    fun `l'en-tete ouvre l'application sur E1`() {
        val m = models(manege)
        render(m, WidgetSizes.Medium) {
            onNode(hasContentDescription(m.list.headerDescription) and hasStartActivityClickAction(WidgetIntents.openApp(context))).assertExists()
        }
    }

    @Test
    fun `le bouton d'actualisation lance le callback du widget et affiche l'indicateur pendant le travail`() {
        render(models(manege), WidgetSizes.Medium) {
            onNode(hasContentDescription("Actualiser") and hasStartActivityClickAction(WidgetActions.refresh(context))).assertExists()
            onNode(isIndeterminateCircularProgressIndicator()).assertDoesNotExist()
        }
        val busy = models(manege, refreshing = true)
        assertEquals("Actualisation en cours", busy.list.refreshDescription)
        render(busy, WidgetSizes.Medium) { onNode(isIndeterminateCircularProgressIndicator()).assertExists() }
    }

    @Test
    fun `defilement - plus de favoris que de place, tous sont dans la liste`() {
        val many = (1..6).map { data(favorite = favorite(id = it.toLong(), line = "$it", stop = "Arrêt $it")) }
        val m = models(*many.toTypedArray())
        assertEquals(6, m.list.rows.size)
        render(m, WidgetSizes.Medium) {
            // Glance compose tous les éléments de la liste (RemoteViews les fait défiler) : aucun n'est perdu.
            (1..6).forEach { onNode(hasText("Arrêt $it")).assertExists() }
        }
    }
}
