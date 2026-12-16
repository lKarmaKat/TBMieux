package dev.karmakat.tbmieux.data.gtfs

import dev.karmakat.tbmieux.domain.GtfsData
import dev.karmakat.tbmieux.testutil.GtfsSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lecture compacte de `stop_times.txt` : séquences d'arrêts dédupliquées, profils de temps, heures ≥ 24:00, données imparfaites. */
class GtfsTimetableBuilderTest {

    private val trips = """
        route_id,service_id,trip_id,trip_headsign,direction_id,shape_id
        01,S1,t1,Fin,0,3
        01,S1,t2,Fin,0,3
        01,S1,t3,Fin,0,3
        01,S2,t4,Fin,1,3
        34,S1,t5,Fin,0,193
    """.trimIndent()

    private fun parse(stopTimes: String, calendar: String? = null, dates: String? = null, tripsText: String = trips): GtfsData =
        GtfsParser().parse(
            GtfsSample.files(
                buildMap {
                    put("trips.txt", tripsText)
                    put("stop_times.txt", stopTimes)
                    put("calendar.txt", calendar ?: CALENDAR)
                    put("calendar_dates.txt", dates)
                },
            ),
        )

    @Test
    fun `des courses identiques partagent sequence et profil, un autre rythme ne change que le profil`() {
        val data = parse(
            """
            trip_id,arrival_time,departure_time,stop_id,stop_sequence
            t1,10:00:00,10:00:00,7553,1
            t1,10:02:00,10:02:00,6829,2
            t1,10:05:00,10:05:00,1601,3
            t2,11:00:00,11:00:00,7553,1
            t2,11:02:00,11:02:00,6829,2
            t2,11:05:00,11:05:00,1601,3
            t3,12:00:00,12:00:00,7553,1
            t3,12:03:00,12:03:00,6829,2
            t3,12:06:00,12:06:00,1601,3
            """.trimIndent(),
        )
        val t = data.timetable
        assertEquals(1, t.patterns.size)
        assertEquals(2, t.profiles.size)
        assertEquals(3, t.trips.size)
        assertEquals(listOf(36_000, 39_600, 43_200), t.trips.map { it.startSeconds })
        assertEquals(t.trips[0].profileId, t.trips[1].profileId)
        assertEquals(
            listOf("bordeaux:StopPoint:BP:7553:LOC", "bordeaux:StopPoint:BP:6829:LOC", "bordeaux:StopPoint:BP:1601:LOC"),
            t.patterns.single().stopRefs,
        )
        assertEquals("bordeaux:Line:01:LOC", t.patterns.single().lineRef)
        // Terminus = nom du dernier arrêt, lu dans stops.txt.
        assertEquals("Floirac Dravemont (av Allende)", t.patterns.single().lastStopName)
        assertArrayEquals3(intArrayOf(0, 120, 300), TimeProfileCodec.decode(t.profiles[0].offsets, 3))
    }

    private fun assertArrayEquals3(expected: IntArray, actual: IntArray) = org.junit.Assert.assertArrayEquals(expected, actual)

    @Test
    fun `le meme parcours dans l'autre sens ou sur une autre ligne est une autre sequence`() {
        val data = parse(
            """
            trip_id,departure_time,stop_id
            t1,10:00:00,A
            t1,10:10:00,B
            t4,10:00:00,A
            t4,10:10:00,B
            t5,10:00:00,A
            t5,10:10:00,B
            """.trimIndent(),
        )
        assertEquals(3, data.timetable.patterns.size)
        assertEquals(setOf("0", "1"), data.timetable.patterns.map { it.directionRef }.toSet())
    }

    @Test
    fun `les heures au dela de 24h sont conservees`() {
        val data = parse(
            """
            trip_id,arrival_time,departure_time,stop_id,stop_sequence
            t1,23:50:00,23:50:00,A,1
            t1,24:05:00,24:05:00,B,2
            t1,25:10:30,25:10:30,C,3
            """.trimIndent(),
        )
        val trip = data.timetable.trips.single()
        assertEquals(23 * 3600 + 50 * 60, trip.startSeconds)
        val offsets = TimeProfileCodec.decode(data.timetable.profiles.single().offsets, 3)
        assertEquals(24 * 3600 + 5 * 60, trip.startSeconds + offsets[1])
        assertEquals(25 * 3600 + 10 * 60 + 30, trip.startSeconds + offsets[2])
    }

    @Test
    fun `l'ordre de stop_sequence prime sur l'ordre du fichier`() {
        val data = parse(
            """
            trip_id,departure_time,stop_id,stop_sequence
            t1,10:10:00,B,2
            t1,10:00:00,A,1
            t1,10:20:00,C,3
            """.trimIndent(),
        )
        assertEquals(listOf("A", "B", "C").map { "bordeaux:StopPoint:BP:$it:LOC" }, data.timetable.patterns.single().stopRefs)
        assertEquals(36_000, data.timetable.trips.single().startSeconds)
    }

    @Test
    fun `une heure manquante est interpolee, sans heure de depart ou d'arrivee la course est ecartee`() {
        val data = parse(
            """
            trip_id,arrival_time,departure_time,stop_id,stop_sequence
            t1,10:00:00,10:00:00,A,1
            t1,,,B,2
            t1,10:10:00,10:10:00,C,3
            t2,,,A,1
            t2,11:10:00,11:10:00,B,2
            """.trimIndent(),
        )
        assertEquals(1, data.timetable.trips.size)
        val offsets = TimeProfileCodec.decode(data.timetable.profiles.single().offsets, 3)
        assertEquals(listOf(0, 300, 600), offsets.toList())
    }

    @Test
    fun `l'heure d'arrivee sert quand le depart est vide`() {
        val data = parse(
            """
            trip_id,arrival_time,departure_time,stop_id,stop_sequence
            t1,10:00:00,,A,1
            t1,10:10:00,,B,2
            """.trimIndent(),
        )
        assertEquals(36_000, data.timetable.trips.single().startSeconds)
    }

    @Test
    fun `course inconnue de trips, course a un seul arret et course revue plus loin sont ignorees sans exception`() {
        val data = parse(
            """
            trip_id,departure_time,stop_id,stop_sequence
            t1,10:00:00,A,1
            t1,10:10:00,B,2
            inconnue,10:00:00,A,1
            inconnue,10:10:00,B,2
            t2,10:00:00,A,1
            t3,11:00:00,A,1
            t3,11:10:00,B,2
            t1,12:00:00,A,1
            t1,12:10:00,B,2
            """.trimIndent(),
        )
        assertEquals(2, data.timetable.trips.size)
        assertEquals(36_000, data.timetable.trips[0].startSeconds)
        assertEquals(39_600, data.timetable.trips[1].startSeconds)
    }

    @Test
    fun `une course dont le service est inconnu est ecartee`() {
        val data = parse(
            """
            trip_id,departure_time,stop_id
            t1,10:00:00,A
            t1,10:10:00,B
            t4,10:00:00,A
            t4,10:10:00,B
            """.trimIndent(),
            calendar = "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\nS1,1,1,1,1,1,0,0,20261201,20271231\n",
        )
        assertEquals(1, data.timetable.trips.size)
    }

    @Test
    fun `calendar_dates seul definit un service, exceptions de type inconnu ignorees`() {
        val data = parse(
            """
            trip_id,departure_time,stop_id
            t4,10:00:00,A
            t4,10:10:00,B
            """.trimIndent(),
            calendar = "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\n",
            dates = "service_id,date,exception_type\nS2,20261225,1\nS2,20270101,1\nS2,20270102,3\nS2,xx,1\n",
        )
        val t = data.timetable
        assertEquals(1, t.trips.size)
        assertEquals(listOf("S2"), t.services.map { it.serviceId })
        assertEquals(0, t.services.single().weekdays)
        assertEquals(listOf(20261225, 20270101), t.serviceDates.map { it.date })
        assertTrue(t.serviceDates.all { it.added })
    }

    @Test
    fun `le calendrier hebdomadaire est lu avec ses bits de jours`() {
        val t = parse("trip_id,departure_time,stop_id\nt1,10:00:00,A\nt1,10:10:00,B\n").timetable
        val s1 = t.services.first { it.serviceId == "S1" }
        assertEquals(0b0011111, s1.weekdays)
        assertEquals(20261201, s1.startDate)
        assertEquals(0b1100000, t.services.first { it.serviceId == "S2" }.weekdays)
    }

    @Test
    fun `colonne obligatoire absente de stop_times ou de calendar - GtfsFormatException`() {
        org.junit.Assert.assertThrows(GtfsFormatException::class.java) { parse("trip_id,stop_sequence\nt1,1\n") }
        org.junit.Assert.assertThrows(GtfsFormatException::class.java) { parse("stop_id,departure_time\nA,10:00:00\n") }
        org.junit.Assert.assertThrows(GtfsFormatException::class.java) { parse("trip_id,departure_time,stop_id\nt1,10:00:00,A\n", calendar = "monday\n1\n") }
    }

    @Test
    fun `parseTime accepte les heures de service et refuse les valeurs invalides`() {
        assertEquals(25 * 3600 + 10 * 60 + 5, GtfsTimetableBuilder.parseTime("25:10:05"))
        assertEquals(8 * 3600 + 5 * 60, GtfsTimetableBuilder.parseTime("8:05"))
        assertNull(GtfsTimetableBuilder.parseTime(""))
        assertNull(GtfsTimetableBuilder.parseTime("ab:cd"))
        assertNull(GtfsTimetableBuilder.parseTime("10:75:00"))
        assertNull(GtfsTimetableBuilder.parseTime(null))
    }

    @Test
    fun `l'extrait du GTFS reel donne des horaires coherents`() {
        val t = GtfsParser().parse(GtfsSample.files()).timetable
        assertTrue(t.trips.size > 50)
        assertTrue("séquences dédupliquées", t.patterns.size < t.trips.size)
        assertTrue(t.trips.all { it.serviceNum in t.services.indices && it.patternId in t.patterns.indices && it.profileId in t.profiles.indices })
        assertTrue(t.profiles.all { TimeProfileCodec.decode(it.offsets, t.patterns[it.patternId].stopRefs.size).last() > 0 })
    }

    private companion object {
        const val CALENDAR = "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\n" +
            "S1,1,1,1,1,1,0,0,20261201,20271231\nS2,0,0,0,0,0,1,1,20261201,20271231\n"
    }
}
