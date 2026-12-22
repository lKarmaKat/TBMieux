package dev.karmakat.tbmieux.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction

@Dao
abstract class GtfsDao {

    @Insert
    protected abstract suspend fun insertRoutes(routes: List<GtfsRouteEntity>)

    @Insert
    protected abstract suspend fun insertStops(stops: List<GtfsStopEntity>)

    @Insert
    protected abstract suspend fun insertShapes(shapes: List<GtfsLineShapeEntity>)

    @Insert
    protected abstract suspend fun insertServices(rows: List<GtfsServiceEntity>)

    @Insert
    protected abstract suspend fun insertServiceDates(rows: List<GtfsServiceDateEntity>)

    @Insert
    protected abstract suspend fun insertPatterns(rows: List<GtfsPatternEntity>)

    @Insert
    protected abstract suspend fun insertPatternStops(rows: List<GtfsPatternStopEntity>)

    @Insert
    protected abstract suspend fun insertProfiles(rows: List<GtfsTimeProfileEntity>)

    @Insert
    protected abstract suspend fun insertTrips(rows: List<GtfsTripEntity>)

    @Query("DELETE FROM gtfs_service")
    protected abstract suspend fun deleteServices()

    @Query("DELETE FROM gtfs_service_date")
    protected abstract suspend fun deleteServiceDates()

    @Query("DELETE FROM gtfs_pattern")
    protected abstract suspend fun deletePatterns()

    @Query("DELETE FROM gtfs_pattern_stop")
    protected abstract suspend fun deletePatternStops()

    @Query("DELETE FROM gtfs_time_profile")
    protected abstract suspend fun deleteProfiles()

    @Query("DELETE FROM gtfs_trip")
    protected abstract suspend fun deleteTrips()

    @Query("DELETE FROM gtfs_route")
    protected abstract suspend fun deleteRoutes()

    @Query("DELETE FROM gtfs_stop")
    protected abstract suspend fun deleteStops()

    @Query("DELETE FROM gtfs_line_shape")
    protected abstract suspend fun deleteShapes()

    /**
     * Remplace les trois tables dans UNE transaction : en cas d'erreur l'ancien contenu reste intact, et les lecteurs ne voient
     * jamais un état intermédiaire.
     */
    @Transaction
    open suspend fun replaceAll(
        routes: List<GtfsRouteEntity>,
        stops: List<GtfsStopEntity>,
        shapes: List<GtfsLineShapeEntity>,
        timetable: GtfsTimetableRows = GtfsTimetableRows.EMPTY,
    ) {
        deleteShapes()
        deleteStops()
        deleteRoutes()
        deleteTrips()
        deleteProfiles()
        deletePatternStops()
        deletePatterns()
        deleteServiceDates()
        deleteServices()
        insertRoutes(routes)
        // SQLite limite le nombre de variables par requête : l'insertion groupée de Room les découpe déjà, on garde des lots raisonnables.
        stops.chunked(1_000).forEach { insertStops(it) }
        shapes.chunked(200).forEach { insertShapes(it) }
        timetable.services.chunked(500).forEach { insertServices(it) }
        timetable.serviceDates.chunked(1_000).forEach { insertServiceDates(it) }
        timetable.patterns.chunked(500).forEach { insertPatterns(it) }
        timetable.patternStops.chunked(1_000).forEach { insertPatternStops(it) }
        timetable.profiles.chunked(500).forEach { insertProfiles(it) }
        timetable.trips.chunked(1_000).forEach { insertTrips(it) }
    }

    /**
     * Comme [replaceAll], mais seulement si les tables sont vides, la vérification faisant partie de la transaction : l'extrait
     * embarqué n'écrase jamais un GTFS arrivé entre-temps (téléchargement concurrent).
     * @return vrai si le contenu a été écrit.
     */
    @Transaction
    open suspend fun replaceAllIfEmpty(
        routes: List<GtfsRouteEntity>,
        stops: List<GtfsStopEntity>,
        shapes: List<GtfsLineShapeEntity>,
        timetable: GtfsTimetableRows = GtfsTimetableRows.EMPTY,
    ): Boolean {
        if (countRoutes() > 0 && countQuays() > 0) return false
        replaceAll(routes, stops, shapes, timetable)
        return true
    }

    @Query("SELECT COUNT(*) FROM gtfs_route")
    abstract suspend fun countRoutes(): Int

    @Query("SELECT COUNT(*) FROM gtfs_stop WHERE locationType = 0")
    abstract suspend fun countQuays(): Int

    @Query("SELECT COUNT(*) FROM gtfs_line_shape WHERE pointCount >= 2")
    abstract suspend fun countTracedShapes(): Int

    /** Réémet à chaque écriture des lignes ou des tracés (la valeur importe peu). */
    @Query("SELECT (SELECT COUNT(*) FROM gtfs_route) + (SELECT COUNT(*) FROM gtfs_line_shape)")
    abstract fun observeGtfsRows(): kotlinx.coroutines.flow.Flow<Int>

    @Query("SELECT * FROM gtfs_route")
    abstract suspend fun allRoutes(): List<GtfsRouteEntity>

    @Query("SELECT * FROM gtfs_line_shape WHERE lineRef = :lineRef AND directionRef = :directionRef")
    abstract suspend fun shape(lineRef: String, directionRef: String): GtfsLineShapeEntity?

    @Query("SELECT * FROM gtfs_stop WHERE stopRef IN (:refs)")
    abstract suspend fun stops(refs: List<String>): List<GtfsStopEntity>

    // --- Horaires (C2) -------------------------------------------------------------------------------------------

    @Query("SELECT COUNT(*) FROM gtfs_trip")
    abstract suspend fun countTrips(): Int

    @Query("SELECT * FROM gtfs_service")
    abstract suspend fun allServices(): List<GtfsServiceEntity>

    @Query("SELECT * FROM gtfs_service_date WHERE date = :date")
    abstract suspend fun serviceDatesOn(date: Int): List<GtfsServiceDateEntity>

    /**
     * Courses du couple qui desservent [stopRef], avec l'indice de l'arrêt dans leur séquence ; [serviceNums] = services en circulation.
     * Les courses qui TERMINENT à l'arrêt (dernier indice) sont exclues : on n'y monte pas, ce n'est pas un passage.
     */
    @Query(
        "SELECT t.tripNum AS tripNum, t.serviceNum AS serviceNum, t.startSeconds AS startSeconds, t.profileId AS profileId, " +
            "ps.idx AS stopIndex, p.lastStopName AS terminus " +
            "FROM gtfs_pattern_stop ps " +
            "JOIN gtfs_pattern p ON p.patternId = ps.patternId " +
            "JOIN gtfs_trip t ON t.patternId = ps.patternId " +
            "WHERE ps.stopRef = :stopRef AND ps.idx < p.stopCount - 1 AND p.lineRef = :lineRef AND p.directionRef = :directionRef AND t.serviceNum IN (:serviceNums)",
    )
    abstract suspend fun tripsAt(stopRef: String, lineRef: String, directionRef: String, serviceNums: List<Int>): List<TripAtStopRow>

    @Query("SELECT * FROM gtfs_time_profile WHERE profileId IN (:ids)")
    abstract suspend fun profiles(ids: List<Int>): List<GtfsTimeProfileEntity>

    @Query("SELECT * FROM gtfs_trip WHERE tripNum = :tripNum")
    abstract suspend fun trip(tripNum: Int): GtfsTripEntity?

    @Query("SELECT * FROM gtfs_pattern WHERE patternId = :patternId")
    abstract suspend fun pattern(patternId: Int): GtfsPatternEntity?

    @Query(
        "SELECT ps.idx AS idx, ps.stopRef AS stopRef, s.name AS name, s.latitude AS latitude, s.longitude AS longitude " +
            "FROM gtfs_pattern_stop ps LEFT JOIN gtfs_stop s ON s.stopRef = ps.stopRef WHERE ps.patternId = :patternId ORDER BY ps.idx",
    )
    abstract suspend fun patternStops(patternId: Int): List<PatternStopRow>

    /** Arrêts de toutes les séquences du couple, dans l'ordre (séquence, rang) : sert à ordonner montée et descente (C4). */
    @Query(
        "SELECT ps.patternId AS patternId, ps.stopRef AS stopRef FROM gtfs_pattern_stop ps " +
            "JOIN gtfs_pattern p ON p.patternId = ps.patternId WHERE p.lineRef = :lineRef AND p.directionRef = :directionRef " +
            "ORDER BY ps.patternId, ps.idx",
    )
    abstract suspend fun stopSequencesOf(lineRef: String, directionRef: String): List<SequenceStopRow>
}

data class SequenceStopRow(val patternId: Int, val stopRef: String)

/** Lignes d'une jointure « courses d'un couple à un arrêt ». */
data class TripAtStopRow(
    val tripNum: Int,
    val serviceNum: Int,
    val startSeconds: Int,
    val profileId: Int,
    val stopIndex: Int,
    val terminus: String,
)

data class PatternStopRow(
    val idx: Int,
    val stopRef: String,
    val name: String?,
    val latitude: Double?,
    val longitude: Double?,
)

/** Lignes des tables d'horaires prêtes à écrire (une seule transaction avec le reste du GTFS). */
class GtfsTimetableRows(
    val services: List<GtfsServiceEntity>,
    val serviceDates: List<GtfsServiceDateEntity>,
    val patterns: List<GtfsPatternEntity>,
    val patternStops: List<GtfsPatternStopEntity>,
    val profiles: List<GtfsTimeProfileEntity>,
    val trips: List<GtfsTripEntity>,
) {
    companion object {
        val EMPTY = GtfsTimetableRows(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    }
}
