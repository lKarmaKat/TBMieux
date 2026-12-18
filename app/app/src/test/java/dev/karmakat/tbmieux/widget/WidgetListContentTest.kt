package dev.karmakat.tbmieux.widget

import android.content.Context
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.EmittableImage
import androidx.glance.EmittableWithText
import androidx.glance.GlanceTheme
import androidx.glance.testing.GlanceNodeMatcher
import androidx.glance.testing.unit.MappedNode
import androidx.glance.appwidget.testing.unit.GlanceAppWidgetUnitTest
import androidx.glance.appwidget.testing.unit.hasRunCallbackClickAction
import androidx.glance.appwidget.testing.unit.hasStartActivityClickAction
import androidx.glance.appwidget.testing.unit.isIndeterminateCircularProgressIndicator
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasAnyDescendant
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
 * Formats moyen et grand (sans en-tête) : textes de la liste, nombre de favoris visibles (sans repère), indicateurs,
 * descriptions TalkBack et cibles de chaque clic (ligne vers E3 du bon favori, bouton d'actualisation du premier favori).
 * Le rendu visuel réel (défilement, découpe) n'est pas vérifié ici : il faut un appareil.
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
    fun `la variante suit la taille reelle`() {
        assertEquals(WidgetVariant.Compact, WidgetSizes.variantOf(WidgetSizes.CompactNarrow))
        assertEquals(WidgetVariant.Compact, WidgetSizes.variantOf(WidgetSizes.CompactWide))
        assertEquals(WidgetVariant.Medium, WidgetSizes.variantOf(WidgetSizes.Medium))
        assertEquals(WidgetVariant.Large, WidgetSizes.variantOf(WidgetSizes.Large))
    }

    @Test
    fun `compact - un seul favori (le premier), meme si le widget en a plusieurs`() = render(models(manege, quinconces), WidgetSizes.CompactWide) {
        onNode(hasText("Manège")).assertExists()
        onNode(hasText("Quinconces")).assertDoesNotExist()
    }

    @Test
    fun `moyen - tous les favoris, deux passages chacun, direction, sans maj sur donnee fraiche`() =
        render(models(manege, quinconces), WidgetSizes.Medium) {
            onNode(hasText("Manège")).assertExists()
            onNode(hasText(" ➜ ARTIGUES BLANCHERIE")).assertExists()
            // Les minutes sont des textes nus (« 4 », « 12 ») suivis d'un « min » unique : la recherche par sous-chaîne est ambiguë, on vérifie le modèle.
            assertEquals(listOf("4 min", "12 min"), models(manege, quinconces).list.rows[0].passages)
            onAllNodes(hasText(" min")).assertCountEquals(2)
            onNode(hasText("Quinconces")).assertExists()
            onNode(hasText(" ➜ LE HAILLAN")).assertExists()
            onNode(hasText("màj 12:59")).assertDoesNotExist()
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
    fun `grand - meme contenu, sans titre de l'application`() = render(models(manege, quinconces), WidgetSizes.Large) {
        onNode(hasText("TBMieux")).assertDoesNotExist()
        onNode(hasText("Manège")).assertExists()
        onAllNodes(hasText(" min")).assertCountEquals(2)
        onNode(hasText("Quinconces")).assertExists()
    }

    @Test
    fun `moyen - pas de titre de l'application`() = render(models(manege), WidgetSizes.Medium) {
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
        render(models(old, fresh), DpSize(360.dp, 180.dp)) {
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
    fun `messages par favori - aucun passage, non charge, donnees anciennes (meme message, avec maj)`() {
        val noDeparture = WidgetState.NoDeparture(favorite(id = 1), LocalTime.of(12, 59), manege.age)
        val notLoaded = WidgetState.NotLoaded(favorite(id = 2, stop = "Gare"))
        val outOfDate = WidgetState.OutOfDate(favorite(id = 3, stop = "Pessac"), LocalTime.of(12, 40))
        val m = models(noDeparture, notLoaded, outOfDate).list
        assertEquals(listOf("Aucun passage prévu", "Non chargé", "Aucun passage prévu"), m.rows.map { it.message })
        assertEquals(listOf(null, null, "màj 12:40"), m.rows.map { it.updatedText })
        assertTrue(m.rows.all { it.passages.isEmpty() })
        assertEquals("màj 12:40", m.updatedText)
        render(models(noDeparture, notLoaded, outOfDate), WidgetSizes.Large) {
            onAllNodes(hasText("Aucun passage prévu")).assertCountEquals(2)
            onNode(hasText("Non chargé")).assertExists()
        }
    }

    @Test
    fun `aucun favori charge - pas d'heure de mise a jour inventee`() {
        val m = models(WidgetState.NotLoaded(favorite())).list
        assertNull(m.updatedText)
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
    fun `le bouton d'actualisation lance le callback du widget et grise la fleche (sans indicateur tournant) pendant le travail`() {
        render(models(manege), WidgetSizes.Medium) {
            onNode(hasContentDescription("Actualiser") and hasStartActivityClickAction(WidgetActions.refresh(context))).assertExists()
            onNode(isIndeterminateCircularProgressIndicator()).assertDoesNotExist()
        }
        val busy = models(manege, refreshing = true)
        assertEquals("Actualisation en cours", busy.list.refreshDescription)
        render(busy, WidgetSizes.Medium) {
            onNode(isIndeterminateCircularProgressIndicator()).assertDoesNotExist()
            onNode(hasContentDescription("Actualisation en cours") and hasStartActivityClickAction(WidgetActions.refresh(context)) and hasAnyDescendant(isImage)).assertExists()
        }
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

    // --- Nombre de favoris visibles (aucun repère « + N autres favoris » : la dernière ligne coupée signale la suite) -------

    private fun manyFavorites(n: Int) = (1..n).map { data(favorite = favorite(id = it.toLong(), line = "$it", stop = "Arrêt $it")) }

    @Test
    fun `nombre de favoris visibles deduit de la hauteur reelle`() {
        // 52 dp par ligne, lignes entières seulement : min(total, floor(hauteur / 52))
        assertEquals(3, visibleFavorites(160.dp, 3))
        assertEquals(2, visibleFavorites(110.dp, 2))
        assertEquals(5, visibleFavorites(260.dp, 5))
        assertEquals(3, visibleFavorites(160.dp, 5)) // 160 / 52 = 3,07 -> 3 lignes
        assertEquals(3, visibleFavorites(180.dp, 6)) // 3,46 -> 3
        assertEquals(1, visibleFavorites(40.dp, 4)) // jamais zéro
        assertEquals(1, visibleFavorites(0.dp, 4))
        assertEquals(4, visibleFavorites(208.dp, 4)) // multiple exact de 52 dp : 4 lignes, rien de coupé
        assertEquals(4, visibleFavorites(208.dp, 6))
        assertEquals(5, visibleFavorites(278.dp, 6)) // 5,35 -> 5
    }

    private val isImage = GlanceNodeMatcher<MappedNode>("image") { it.value.emittable is EmittableImage }

    private val startsWithPlus = GlanceNodeMatcher<MappedNode>("texte commençant par « + »") { node ->
        val emittable = node.value.emittable
        emittable is EmittableWithText && emittable.text.startsWith("+")
    }

    @Test
    fun `aucun repere « + N autres favoris » meme quand des favoris sont caches`() {
        val m = models(*manyFavorites(5).toTypedArray())
        render(m, DpSize(250.dp, 160.dp)) {
            // aucun nœud texte ne commence par « + »
            onNode(startsWithPlus).assertDoesNotExist()
            // la liste défile : tous les favoris sont composés
            (1..5).forEach { onNode(hasText("Arrêt $it")).assertExists() }
        }
    }

    @Test
    fun `compact et liste - meme nombre de passages avec l'icone information, a la largeur limite`() {
        val info = data(ageSeconds = 30, inMinutes = 4, thenInMinutes = 12, alert = AlertLevel.Information)
        val m = models(info)
        // 175 dp : sans l'icône (22 dp) deux passages tiendraient, avec elle un seul
        render(m, DpSize(175.dp, 48.dp)) { onNode(hasText("12")).assertDoesNotExist() }
        runGlanceAppWidgetUnitTest {
            setContext(context)
            setAppWidgetSize(DpSize(175.dp, 104.dp))
            provideComposable { GlanceTheme { ListLayout(m.list) } }
            onNode(hasText("4")).assertExists()
            onNode(hasText("12")).assertDoesNotExist()
        }
        val plain = models(data(ageSeconds = 30, inMinutes = 4, thenInMinutes = 12))
        render(plain, DpSize(175.dp, 48.dp)) { onNode(hasText("12")).assertExists() }
    }

    @Test
    fun `harnais statique - memes lignes visibles que le calcul, sans les cachees ni repere`() = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(DpSize(250.dp, 160.dp))
        provideComposable { WidgetContent(models(*manyFavorites(5).toTypedArray()), staticRows = true) }
        onNode(hasText("Arrêt 1")).assertExists()
        onNode(hasText("Arrêt 2")).assertExists()
        onNode(hasText("Arrêt 3")).assertExists()
        onNode(hasText("Arrêt 4")).assertDoesNotExist()
        onNode(hasText("+ 2 autres favoris")).assertDoesNotExist()
    }

    @Test
    fun `trois favoris sur une hauteur de pose par defaut (3 cellules)`() {
        // Taille de pose : 3 cellules de haut ≈ 70 × 3 − 30 = 180 dp
        assertEquals(3, visibleFavorites(180.dp, 3))
        assertEquals(1, visibleFavorites(180.dp, 1))
        assertEquals(1, visibleFavorites(110.dp, 1))
    }

    @Test
    fun `la ligne d'echec reduit la place des favoris`() {
        assertEquals(3, visibleFavorites(180.dp, 3, reserved = 0.dp))
        // 180 - 16 = 164 -> 3 lignes tiennent encore, avec 3 comme avec 4 favoris
        assertEquals(3, visibleFavorites(180.dp, 3, reserved = FailureLineHeight))
        assertEquals(3, visibleFavorites(180.dp, 4, reserved = FailureLineHeight))
        assertEquals(2, visibleFavorites(150.dp, 3, reserved = FailureLineHeight)) // 134 -> 2
    }

    // --- Passages qui tiennent dans la largeur --------------------------------------------------------------------------

    private val three = listOf(NextPassage("1 min"), NextPassage("8 min"), NextPassage("23:30"))

    @Test
    fun `trois passages seulement si la largeur le permet, le premier toujours`() {
        assertEquals(3, fittingPassages(three, 400.dp, WidgetTextSizes.first, WidgetTextSizes.next, WidgetTextSizes.unit).size)
        // ligne de 180 dp : marge 10, bouton 44, pastille ~30, écart 10 -> ~86 dp pour les passages
        assertEquals(2, fittingPassages(three, 86.dp, WidgetTextSizes.first, WidgetTextSizes.next, WidgetTextSizes.unit).size)
        assertEquals(1, fittingPassages(three, 20.dp, WidgetTextSizes.first, WidgetTextSizes.next, WidgetTextSizes.unit).size)
        assertEquals(1, fittingPassages(listOf(NextPassage("4 min")), 5.dp, WidgetTextSizes.first, WidgetTextSizes.next, WidgetTextSizes.unit).size)
    }

    @Test
    fun `l'icone d'horaire theorique est comptee dans la largeur`() {
        val plain = estimatedPassagesWidth(listOf(NextPassage("23:30"), NextPassage("23:40")), WidgetTextSizes.first, WidgetTextSizes.next, WidgetTextSizes.unit)
        val withIcon = estimatedPassagesWidth(listOf(NextPassage("23:30", theoretical = true), NextPassage("23:40")), WidgetTextSizes.first, WidgetTextSizes.next, WidgetTextSizes.unit)
        assertTrue(withIcon > plain)
    }

    @Test
    fun `ligne de 180 dp - deux passages tiennent, pas de troisieme tronque`() {
        render(models(manege), DpSize(180.dp, 110.dp)) {
            onNode(hasText("4")).assertExists()
            onNode(hasText("12")).assertExists()
        }
    }

    // --- Bouton d'actualisation, perturbation, échec ----------------------------------------------------------------------

    @Test
    fun `un seul bouton d'actualisation en liste, sur le premier favori`() {
        render(models(manege, quinconces, lineA), WidgetSizes.Large) {
            onAllNodes(hasContentDescription("Actualiser")).assertCountEquals(1)
        }
    }

    @Test
    fun `echec de l'actualisation - message en bas, dernieres donnees conservees, dit avec le bouton`() {
        val m = factory.createModels(7, listOf(manege, quinconces), refreshing = false, refreshFailed = true)
        assertTrue(m.list.refreshFailed)
        assertEquals("Actualiser, dernière actualisation échouée, appuyez pour réessayer", m.list.refreshDescription)
        render(m, WidgetSizes.Large) {
            onNode(hasText("Échec, réessayez")).assertExists()
            onNode(hasText("Manège")).assertExists()
            // une seule cible : le bouton porte l'échec, aucune autre description ne le répète
            onAllNodes(hasContentDescription(m.list.refreshDescription) and hasStartActivityClickAction(WidgetActions.refresh(context))).assertCountEquals(1)
        }
        assertFalse(models(manege).list.refreshFailed)
    }
}
