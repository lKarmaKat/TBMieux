package dev.karmakat.tbmieux.domain

import dev.karmakat.tbmieux.testutil.step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parties pures de la carte d'un trajet (C4) : arrêts proposés, sous-tracé, superposition, cadrage. */
class TripMapTest {
    private val sequences = listOf(
        listOf("A", "B", "C", "D", "E"),
        // Variante courte (terminus en C) et variante qui part de B.
        listOf("A", "B", "C"),
        listOf("B", "C", "F"),
    )

    @Test
    fun `descente - seuls les arrets apres la montee dans le sens sont proposes`() {
        assertEquals(setOf("C", "D", "E", "F"), stopsAfter(sequences, "B"))
        assertEquals(setOf("E"), stopsAfter(sequences, "D"))
    }

    @Test
    fun `descente - la montee elle-meme et les arrets avant ne sont pas proposes`() {
        val after = stopsAfter(sequences, "C")
        assertTrue("C" !in after)
        assertTrue("A" !in after && "B" !in after)
        assertEquals(setOf("D", "E", "F"), after)
    }

    @Test
    fun `descente - un terminus n'a aucun arret apres lui et une montee inconnue donne un ensemble vide`() {
        assertEquals(emptySet<String>(), stopsAfter(listOf(listOf("A", "B")), "B"))
        assertEquals(emptySet<String>(), stopsAfter(sequences, "Z"))
    }

    @Test
    fun `descente - une boucle qui repasse par la montee ne propose que ce qui suit la premiere occurrence`() {
        val loop = listOf(listOf("A", "B", "C", "A", "D"))
        assertEquals(setOf("B", "C", "D"), stopsAfter(loop, "A"))
    }

    @Test
    fun `descente - un arret repete (A B A C) est propose une seule fois, sans la montee`() {
        val repeated = listOf(listOf("A", "B", "A", "C"))
        assertEquals(setOf("B", "C"), stopsAfter(repeated, "A"))
        assertEquals(setOf("A", "C"), stopsAfter(repeated, "B"))
        assertEquals(setOf("A", "B", "C"), stopsOfSequences(repeated))
    }

    @Test
    fun `montee - tous les arrets des sequences du couple`() {
        assertEquals(setOf("A", "B", "C", "D", "E", "F"), stopsOfSequences(sequences))
        assertEquals(emptySet<String>(), stopsOfSequences(emptyList()))
    }

    private val line = (0..10).map { GeoPoint(44.80 + it * 0.01, -0.60) }

    @Test
    fun `sous-trace - de la montee a la descente, extremites projetees sur la ligne`() {
        val path = subPath(line, GeoPoint(44.83, -0.6001), GeoPoint(44.87, -0.5999))
        assertEquals(44.83, path.first().latitude, 1e-3)
        assertEquals(44.87, path.last().latitude, 1e-3)
        // Sommets du milieu conservés : 44.84, 44.85, 44.86.
        assertEquals(listOf(44.83, 44.84, 44.85, 44.86, 44.87), path.map { Math.round(it.latitude * 100) / 100.0 })
    }

    @Test
    fun `sous-trace - sans descente, jusqu'au bout du trace`() {
        val path = subPath(line, GeoPoint(44.85, -0.60), null)
        assertEquals(GeoPoint(44.90, -0.60), path.last())
        assertEquals(44.85, path.first().latitude, 1e-3)
    }

    @Test
    fun `sous-trace - descente avant la montee dans le trace, le trace entier est rendu`() {
        assertEquals(line, subPath(line, GeoPoint(44.87, -0.60), GeoPoint(44.83, -0.60)))
    }

    @Test
    fun `sous-trace - sans trace, une droite entre les arrets`() {
        val a = GeoPoint(44.8, -0.6)
        val b = GeoPoint(44.9, -0.5)
        assertEquals(listOf(a, b), subPath(emptyList(), a, b))
        assertEquals(listOf(a), subPath(listOf(a), a, null))
    }

    private val positions = mapOf(
        "A" to GeoPoint(44.80, -0.60),
        "C" to GeoPoint(44.85, -0.60),
        "D" to GeoPoint(44.851, -0.595),
        "E" to GeoPoint(44.90, -0.60),
    )
    private val shapes = mapOf(("L1" to "0") to line)
    private val colors: (Step) -> Pair<Int, Int> = { if (it.lineRef == "L1") 0xFF0000FF.toInt() to 0xFF8888FF.toInt() else 0xFF00AA00.toInt() to 0xFF88DD88.toInt() }

    @Test
    fun `superposition - trace colore par etape, pastilles de montee et de descente, marche en pointille entre les etapes`() {
        val steps = listOf(step("L1", "A", "0", "C"), step("L2", "D", "0", "E"))
        val overlay = buildTripOverlay(0, steps, shapes, positions, colors)
        val solid = overlay.segments.filter { !it.dashed }
        assertEquals(listOf(0, 1), solid.map { it.stepIndex })
        assertEquals(0xFF0000FF.toInt(), solid[0].colorLight)
        assertEquals(0xFF88DD88.toInt(), solid[1].colorDark)
        val walks = overlay.segments.filter { it.dashed }
        assertEquals(1, walks.size)
        assertNull(walks.single().stepIndex)
        assertEquals(listOf(positions.getValue("C"), positions.getValue("D")), walks.single().points)
        assertEquals(
            listOf(0 to MarkerKind.Board, 0 to MarkerKind.Alight, 1 to MarkerKind.Board, 1 to MarkerKind.Alight),
            overlay.markers.map { it.stepIndex to it.kind },
        )
    }

    @Test
    fun `superposition - correspondance au meme arret, aucune marche dessinee`() {
        val steps = listOf(step("L1", "A", "0", "C"), step("L2", "C", "0", "E"))
        val overlay = buildTripOverlay(0, steps, shapes, positions, colors)
        assertTrue(overlay.segments.none { it.dashed })
    }

    @Test
    fun `superposition - un arret de montee inconnu n'est pas dessine et ne casse pas les etapes suivantes`() {
        val steps = listOf(step("L1", "?", "0", "C"), step("L2", "D", "0", "E"))
        val overlay = buildTripOverlay(0, steps, shapes, positions, colors)
        assertEquals(setOf(1), overlay.markers.map { it.stepIndex }.toSet())
        assertTrue(overlay.segments.none { it.dashed })
    }

    @Test
    fun `superposition - une etape sans arret de descente montre la ligne depuis la montee, sans pastille de descente`() {
        val steps = listOf(step("L1", "A", "0", ""))
        val overlay = buildTripOverlay(0, steps, shapes, positions, colors)
        assertEquals(listOf(MarkerKind.Board), overlay.markers.map { it.kind })
        assertEquals(1, overlay.segments.size)
        assertEquals(positions.getValue("A").latitude, overlay.segments.single().points.first().latitude, 1e-6)
    }

    @Test
    fun `superposition - la bulle est sur la montee de l'etape choisie, sinon sur la premiere`() {
        val steps = listOf(step("L1", "A", "0", "C"), step("L2", "D", "0", "E"))
        val overlay = buildTripOverlay(1, steps, shapes, positions, colors)
        assertEquals(0, overlay.bubbleMarker?.stepIndex)
        assertEquals(1, overlay.withSelectedStep(1).bubbleMarker?.stepIndex)
        assertEquals("L2", overlay.withSelectedStep(1).bubbleMarker?.lineCode)
        assertEquals(1, overlay.itineraryIndex)
    }

    @Test
    fun `superposition - rien a dessiner donne une superposition vide`() {
        assertTrue(buildTripOverlay(0, listOf(step("L1", "?", "0", "?")), shapes, positions, colors).isEmpty)
        assertNull(buildTripOverlay(0, emptyList(), shapes, positions, colors).bubbleMarker)
    }

    @Test
    fun `cadrage - le centre et le zoom suivent l'etendue`() {
        assertNull(frameOf(emptyList()))
        val near = frameOf(listOf(GeoPoint(44.8400, -0.6400), GeoPoint(44.8402, -0.6402)))!!
        assertEquals(MapDefaults.STOP_ZOOM, near.second, 0.0)
        val wide = frameOf(listOf(GeoPoint(44.80, -0.60), GeoPoint(44.90, -0.50)))!!
        assertTrue(wide.second < near.second)
        assertEquals(44.85, wide.first.latitude, 1e-9)
        assertNotNull(wide.first)
    }

    @Test
    fun `orderedStopRefs - ordre du parcours, variantes fusionnees sans doublon`() {
        assertEquals(listOf("A", "B", "C", "D"), orderedStopRefs(listOf(listOf("A", "B", "C"), listOf("A", "C", "D"))))
        assertEquals(emptyList<String>(), orderedStopRefs(emptyList()))
    }

    @Test
    fun `nextStopRefs - arret suivant dans le sens, rien pour un terminus ou un arret absent`() {
        val sequences = listOf(listOf("A", "B", "C"))
        assertEquals(mapOf("A" to "B", "B" to "C"), nextStopRefs(sequences, setOf("A", "B", "C", "Z")))
    }
}
