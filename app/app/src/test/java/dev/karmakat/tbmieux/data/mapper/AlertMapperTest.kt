package dev.karmakat.tbmieux.data.mapper

import dev.karmakat.tbmieux.TestResources
import dev.karmakat.tbmieux.data.api.TbmApiException
import dev.karmakat.tbmieux.data.api.TbmJson
import dev.karmakat.tbmieux.data.api.dto.GeneralMessageResponse
import dev.karmakat.tbmieux.domain.AlertChannel
import java.time.Instant
import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertMapperTest {

    private fun batch(json: String) = TbmJson.decodeFromString<GeneralMessageResponse>(json).toAlertBatch()

    /** Construit une réponse : [delivery] reçoit les attributs de la livraison, [messages] la liste brute. */
    private fun response(messages: String, delivery: String = """"ResponseTimestamp":"2026-12-15T12:00:00Z","Status":true""") =
        """{"Siri":{"ServiceDelivery":{"GeneralMessageDelivery":[{$delivery,"GeneralMessage":[$messages]}]}}}"""

    private fun message(
        id: String? = "m1",
        channel: String? = "Perturbation",
        lines: List<String> = listOf("L1"),
        short: String? = "Court",
        long: String? = "Long",
        validUntil: String? = "2026-12-31T22:59:00Z",
        version: Long? = 1,
    ): String {
        val texts = listOfNotNull(
            short?.let { """{"MessageType":"shortMessage","MessageText":{"value":${quote(it)},"lang":"fr"}}""" },
            long?.let { """{"MessageType":"longMessage","MessageText":{"value":${quote(it)},"lang":"fr"}}""" },
        )
        return buildString {
            append("{")
            id?.let { append(""""InfoMessageIdentifier":{"value":"$it"},""") }
            version?.let { append(""""InfoMessageVersion":$it,""") }
            channel?.let { append(""""InfoChannelRef":{"value":"$it"},""") }
            validUntil?.let { append(""""ValidUntilTime":"$it",""") }
            append(""""Content":{"LineRef":[${lines.joinToString(",") { """{"value":"$it"}""" }}],"StopPointRef":[],"Message":[${texts.joinToString(",")}]}}""")
        }
    }

    private fun quote(text: String) = kotlinx.serialization.json.JsonPrimitive(text).toString()

    // --- Échantillon réel (specs/exemples/general-message.json : 2 messages sur 77) ------------------

    @Test
    fun `echantillon reel - messages, lignes, canaux, fin de validite, aucun arret`() {
        val result = batch(TestResources.example("general-message.json"))
        assertEquals(Instant.parse("2026-12-15T12:04:46Z"), result.responseAt)
        assertEquals(
            listOf("bordeaux:Line:460:LOC", "bordeaux:Line:07:LOC", "bordeaux:Line:05:LOC"),
            result.alerts.map { it.lineRef },
        )
        assertEquals(listOf(AlertChannel.Perturbation, AlertChannel.Perturbation, AlertChannel.Information), result.alerts.map { it.channel })
        val info = result.alerts.last()
        assertTrue(info.longText!!.contains("\n\nDirection Bassins à Flot :"))
        assertEquals(false, info.longText!!.contains("\r"))
        assertEquals(Instant.parse("2026-12-31T22:59:00Z"), result.alerts.first().validUntil)
    }

    @Test
    fun `reponse reelle complete - 77 messages, textes nettoyes (ignore si copie absente)`() {
        val file = TestResources.realData("/tmp/msg.json")
        org.junit.Assume.assumeTrue("copie réelle absente", file != null)
        val result = batch(file!!.readText())
        assertEquals(77, result.alerts.map { it.id }.distinct().size)
        assertEquals(201, result.alerts.size) // 201 couples (message, ligne)
        assertEquals(67, result.alerts.filter { it.channel == AlertChannel.Perturbation }.map { it.id }.distinct().size)
        assertEquals(9, result.alerts.filter { it.validUntil == null }.map { it.id }.distinct().size)
        assertTrue(result.alerts.all { it.shortText != null && it.longText != null })
        assertTrue(result.alerts.all { a -> listOfNotNull(a.shortText, a.longText).none { '\r' in it || '\t' in it || "\n\n\n" in it || '\u0000' in it } })
        assertTrue(result.alerts.all { it.shortText!!.length <= 300 && it.longText!!.length <= 4_000 && '\n' !in it.shortText!! })
    }

    // --- Cas limites ---------------------------------------------------------------------------------

    @Test
    fun `texte sans court ou sans long`() {
        val alerts = batch(response(message(id = "a", short = null, long = "Seulement long") + "," + message(id = "b", short = "Seulement court", long = null) + "," + message(id = "c", short = null, long = null))).alerts
        val byId = alerts.associateBy { it.id }
        assertNull(byId.getValue("a").shortText)
        assertEquals("Seulement long", byId.getValue("a").longText)
        assertEquals("Seulement court", byId.getValue("b").shortText)
        assertNull(byId.getValue("b").longText)
        assertNull(byId.getValue("c").shortText)
        assertNull(byId.getValue("c").longText)
    }

    @Test
    fun `texte court ou long vide ou blanc apres nettoyage donne null`() {
        val alert = batch(response(message(short = "  \u200B ", long = "\n\n"))).alerts.single()
        assertNull(alert.shortText)
        assertNull(alert.longText)
    }

    @Test
    fun `validUntil absent ou illisible donne null, present est converti`() {
        val alerts = batch(
            response(
                message(id = "sans", validUntil = null) + "," + message(id = "casse", validUntil = "pas une date") + "," +
                    message(id = "ok", validUntil = "2027-01-01T04:00:00Z"),
            ),
        ).alerts.associateBy { it.id }
        assertNull(alerts.getValue("sans").validUntil)
        assertNull(alerts.getValue("casse").validUntil)
        assertEquals(Instant.parse("2027-01-01T04:00:00Z"), alerts.getValue("ok").validUntil)
    }

    @Test
    fun `canal inconnu ou absent ramene a Information, casse tolerante`() {
        val alerts = batch(
            response(
                message(id = "inconnu", channel = "Travaux") + "," + message(id = "absent", channel = null) + "," +
                    message(id = "casse", channel = " perturbation ") + "," + message(id = "info", channel = "Information"),
            ),
        ).alerts.associateBy { it.id }
        assertEquals(AlertChannel.Information, alerts.getValue("inconnu").channel)
        assertEquals(AlertChannel.Information, alerts.getValue("absent").channel)
        assertEquals(AlertChannel.Perturbation, alerts.getValue("casse").channel)
        assertEquals(AlertChannel.Information, alerts.getValue("info").channel)
    }

    @Test
    fun `plusieurs LineRef - une alerte par ligne, doublons et vides ecartes`() {
        val alerts = batch(response(message(lines = listOf("L1", "L2", "L1", " ", "L3 ")))).alerts
        assertEquals(listOf("L1", "L2", "L3"), alerts.map { it.lineRef })
        assertEquals(setOf("m1"), alerts.map { it.id }.toSet())
        assertEquals(1, alerts.map { it.shortText }.distinct().size)
    }

    @Test
    fun `message sans ligne ignore, message sans identifiant ignore`() {
        val alerts = batch(response(message(id = "sans-ligne", lines = emptyList()) + "," + message(id = null) + "," + message(id = "ok"))).alerts
        assertEquals(listOf("ok"), alerts.map { it.id })
    }

    @Test
    fun `identifiant en double - seule la version la plus recente est gardee, ses lignes sont reunies`() {
        val alerts = batch(
            response(
                message(id = "d", version = 1, short = "ancien", lines = listOf("L1")) + "," +
                    message(id = "d", version = 3, short = "recent", lines = listOf("L2")) + "," +
                    message(id = "d", version = 3, short = "recent", lines = listOf("L3")),
            ),
        ).alerts
        assertEquals(listOf("L2", "L3"), alerts.map { it.lineRef })
        assertEquals(setOf("recent"), alerts.map { it.shortText }.toSet())
        assertEquals(setOf(3L), alerts.map { it.version }.toSet())
    }

    @Test
    fun `HTML retire des textes, texte demesure tronque`() {
        val alert = batch(response(message(short = "<b>Titre</b><br>suite", long = "A".repeat(9_000)))).alerts.single()
        assertEquals("Titre suite", alert.shortText)
        assertEquals(4_000, alert.longText!!.length)
        assertTrue(alert.longText!!.endsWith("…"))
    }

    // --- Réponses invalides : exception, jamais « aucun message » -------------------------------------

    @Test
    fun `reponse sans livraison - exception`() {
        assertThrows(TbmApiException::class.java) { batch("{}") }
        assertThrows(TbmApiException::class.java) { batch("""{"Siri":{"ServiceDelivery":{}}}""") }
        assertThrows(TbmApiException::class.java) { batch("""{"Siri":{"ServiceDelivery":{"GeneralMessageDelivery":[]}}}""") }
    }

    @Test
    fun `reponse sans ResponseTimestamp exploitable - exception`() {
        assertThrows(TbmApiException::class.java) { batch(response(message(), delivery = """"Status":true""")) }
        assertThrows(TbmApiException::class.java) { batch(response(message(), delivery = """"ResponseTimestamp":"hier"""")) }
    }

    @Test
    fun `messages dont aucun n'a d'identifiant - exception`() {
        assertThrows(TbmApiException::class.java) { batch(response(message(id = null) + "," + message(id = null))) }
    }

    @Test
    fun `livraison vide avec Status false - marquee a confirmer, car indiscernable d'une panne`() {
        val result = batch(response("", delivery = """"ResponseTimestamp":"2026-12-15T12:00:00Z","Status":false"""))
        assertTrue(result.unconfirmedEmpty)
        assertTrue(result.alerts.isEmpty())
        assertEquals(false, batch(response("", delivery = """"ResponseTimestamp":"2026-12-15T12:00:00Z","Status":true""")).unconfirmedEmpty)
        assertEquals(false, batch(response(message(), delivery = """"ResponseTimestamp":"2026-12-15T12:00:00Z","Status":false""")).unconfirmedEmpty)
    }

    @Test
    fun `ErrorCondition present - erreur serveur, avec ou sans messages, nul toleré`() {
        val error = """"ResponseTimestamp":"2026-12-15T12:00:00Z","Status":false,"ErrorCondition":{"OtherError":{"ErrorText":"panne"}}"""
        assertThrows(TbmApiException::class.java) { batch(response("", delivery = error)) }
        assertThrows(TbmApiException::class.java) { batch(response(message(), delivery = error)) }
        val nul = """"ResponseTimestamp":"2026-12-15T12:00:00Z","Status":true,"ErrorCondition":null"""
        assertEquals(1, batch(response(message(), delivery = nul)).alerts.size)
    }

    @Test
    fun `les champs communs a un message sont calcules une fois pour toutes ses lignes`() {
        val alerts = batch(response(message(lines = listOf("L1", "L2", "L3")))).alerts
        assertTrue(alerts[0].shortText === alerts[1].shortText && alerts[1].shortText === alerts[2].shortText)
        assertTrue(alerts[0].longText === alerts[2].longText)
    }

    @Test
    fun `ValidUntilTime present mais illisible est journalise, absent ou valide non`() {
        val warnings = mutableListOf<String>()
        TbmJson.decodeFromString<GeneralMessageResponse>(
            response(message(id = "casse", validUntil = "pas une date") + "," + message(id = "absent", validUntil = null) + "," + message(id = "ok")),
        ).toAlertBatch { warnings += it }
        assertEquals(1, warnings.size)
        assertTrue(warnings.single().contains("casse"))
    }

    @Test
    fun `Status false avec des messages est valide - la vraie reponse du reseau le porte`() {
        val result = batch(response(message(), delivery = """"ResponseTimestamp":"2026-12-15T12:00:00Z","Status":false"""))
        assertEquals(1, result.alerts.size)
    }

    // --- Jeux valides sans message actif ---------------------------------------------------------------

    @Test
    fun `jeu valide sans aucun message - valide, remplace le cache`() {
        val result = batch(response("", delivery = """"ResponseTimestamp":"2026-12-15T12:00:00Z","Status":true"""))
        assertTrue(result.alerts.isEmpty())
        assertEquals(Instant.parse("2026-12-15T12:00:00Z"), result.responseAt)
    }

    @Test
    fun `jeu valide dont tous les messages sont echus - valide (le filtre actif releve de l'affichage)`() {
        val result = batch(response(message(validUntil = "2020-01-01T00:00:00Z")))
        assertEquals(1, result.alerts.size)
    }

    // --- Entités ----------------------------------------------------------------------------------------

    @Test
    fun `aller-retour entite`() {
        val alerts = batch(response(message(lines = listOf("L1", "L2")))).alerts
        val entities = alerts.toEntities(Instant.ofEpochMilli(42))
        assertEquals(listOf(42L, 42L), entities.map { it.fetchedAt })
        assertEquals(alerts, entities.map { it.toDomain() })
    }
}
