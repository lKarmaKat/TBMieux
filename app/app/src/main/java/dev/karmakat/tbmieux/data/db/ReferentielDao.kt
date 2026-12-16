package dev.karmakat.tbmieux.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import dev.karmakat.tbmieux.domain.normalizeForSearch
import kotlinx.coroutines.flow.Flow

@Dao
abstract class ReferentielDao {

    // --- Écriture -----------------------------------------------------------------------

    @Insert
    protected abstract suspend fun insertLines(lines: List<LineEntity>)

    @Insert
    protected abstract suspend fun insertDirections(directions: List<LineDirectionEntity>)

    @Insert
    protected abstract suspend fun insertAreas(areas: List<StopAreaEntity>)

    @Insert
    protected abstract suspend fun insertStopPoints(stopPoints: List<StopPointEntity>)

    @Insert
    protected abstract suspend fun insertStopPointLines(links: List<StopPointLineEntity>)

    @Query("DELETE FROM line")
    protected abstract suspend fun deleteLines()

    @Query("DELETE FROM line_direction")
    protected abstract suspend fun deleteDirections()

    @Query("DELETE FROM stop_area")
    protected abstract suspend fun deleteAreas()

    @Query("DELETE FROM stop_point")
    protected abstract suspend fun deleteStopPoints()

    @Query("DELETE FROM stop_point_line")
    protected abstract suspend fun deleteStopPointLines()

    /**
     * Remplace l'ensemble des référentiels dans une seule transaction : en cas d'erreur,
     * l'ancien contenu reste intact ; les lecteurs ne voient jamais un état intermédiaire.
     */
    @Transaction
    open suspend fun replaceAll(
        lines: List<LineEntity>,
        directions: List<LineDirectionEntity>,
        areas: List<StopAreaEntity>,
        stopPoints: List<StopPointEntity>,
        stopPointLines: List<StopPointLineEntity>,
    ) {
        deleteStopPointLines()
        deleteStopPoints()
        deleteAreas()
        deleteDirections()
        deleteLines()
        insertLines(lines)
        insertDirections(directions)
        insertAreas(areas)
        insertStopPoints(stopPoints)
        insertStopPointLines(stopPointLines)
        // Même transaction : les favoris dont l'arrêt ou la ligne a disparu sont marqués au moment où le référentiel change.
        reconcileFavoriteObsolescence()
    }

    /**
     * Marque « obsolète » (jamais supprimé) tout favori dont l'arrêt ou la ligne n'est plus dans le référentiel, ou dont
     * l'arrêt existe mais ne dessert plus la ligne (couple absent de stop_point_line), et lève la marque quand tout y est de
     * nouveau. Sans effet tant que les lignes, les arrêts ou les liaisons sont vides (premier lancement, référentiel non
     * chargé) : un référentiel vide ne doit jamais rendre tous les favoris obsolètes. La garde `obsolete <> ...` évite de
     * réécrire les lignes inchangées (pas d'émission inutile des flux observés).
     */
    @Query(
        """
        UPDATE favorite SET obsolete = CASE
            WHEN stopPointRef NOT IN (SELECT stopPointRef FROM stop_point)
              OR lineRef NOT IN (SELECT lineRef FROM line)
              OR NOT EXISTS (SELECT 1 FROM stop_point_line spl WHERE spl.stopPointRef = favorite.stopPointRef AND spl.lineRef = favorite.lineRef)
            THEN 1 ELSE 0 END
        WHERE (SELECT COUNT(*) FROM line) > 0 AND (SELECT COUNT(*) FROM stop_point) > 0 AND (SELECT COUNT(*) FROM stop_point_line) > 0
          AND obsolete <> CASE
            WHEN stopPointRef NOT IN (SELECT stopPointRef FROM stop_point)
              OR lineRef NOT IN (SELECT lineRef FROM line)
              OR NOT EXISTS (SELECT 1 FROM stop_point_line spl WHERE spl.stopPointRef = favorite.stopPointRef AND spl.lineRef = favorite.lineRef)
            THEN 1 ELSE 0 END
        """,
    )
    abstract suspend fun reconcileFavoriteObsolescence()

    // --- Comptages ----------------------------------------------------------------------

    /** Toutes les lignes du référentiel, réémises à chaque remplacement (codes affichés des perturbations). */
    @Query("SELECT * FROM line")
    abstract fun observeLines(): Flow<List<LineEntity>>

    @Query("SELECT COUNT(*) FROM line")
    abstract fun observeLineCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM stop_point")
    abstract fun observeStopPointCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM stop_area")
    abstract suspend fun countAreas(): Int

    @Query("SELECT COUNT(*) FROM line")
    abstract suspend fun countLines(): Int

    @Query("SELECT COUNT(*) FROM stop_point")
    abstract suspend fun countStopPoints(): Int

    // --- Lecture ------------------------------------------------------------------------

    @Query(
        """
        SELECT * FROM stop_area
        WHERE normalizedName LIKE :containsPattern ESCAPE '\'
        ORDER BY CASE WHEN normalizedName LIKE :prefixPattern ESCAPE '\' THEN 0 ELSE 1 END,
                 normalizedName, areaRef
        LIMIT :limit
        """,
    )
    protected abstract suspend fun searchAreasByPatterns(
        containsPattern: String,
        prefixPattern: String,
        limit: Int,
    ): List<StopAreaEntity>

    /**
     * Zones dont le nom contient [query] (insensible à la casse et aux accents) ;
     * les noms qui commencent par [query] sont classés en premier.
     */
    open suspend fun searchAreas(query: String, limit: Int = 50): List<StopAreaEntity> {
        val normalized = normalizeForSearch(query)
        if (normalized.isEmpty()) return emptyList()
        val escaped = normalized.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return searchAreasByPatterns("%$escaped%", "$escaped%", limit)
    }

    @Query("SELECT * FROM stop_area WHERE areaRef = :areaRef")
    abstract suspend fun getArea(areaRef: String): StopAreaEntity?

    @Transaction
    @Query("SELECT * FROM stop_point WHERE areaRef = :areaRef ORDER BY stopPointRef")
    abstract suspend fun stopPointsOfArea(areaRef: String): List<StopPointWithLines>

    /** Arrêts physiques desservis par au moins une ligne (la carte n'affiche pas les arrêts inactifs). */
    @Transaction
    @Query("SELECT * FROM stop_point sp WHERE EXISTS (SELECT 1 FROM stop_point_line spl WHERE spl.stopPointRef = sp.stopPointRef)")
    abstract suspend fun servedStopPoints(): List<StopPointWithLines>

    @Transaction
    @Query("SELECT * FROM stop_point WHERE stopPointRef = :stopPointRef")
    abstract suspend fun getStopPoint(stopPointRef: String): StopPointWithLines?

    /** Lignes desservant au moins un arrêt de la zone. */
    @Query(
        """
        SELECT DISTINCT l.* FROM line l
        JOIN stop_point_line spl ON spl.lineRef = l.lineRef
        JOIN stop_point sp ON sp.stopPointRef = spl.stopPointRef
        WHERE sp.areaRef = :areaRef
        ORDER BY l.code, l.lineRef
        """,
    )
    abstract suspend fun linesOfArea(areaRef: String): List<LineEntity>

    /** Lignes desservant au moins un arrêt de chacune des zones données. */
    @Query(
        """
        SELECT DISTINCT sp.areaRef AS areaRef, l.lineRef AS lineRef, l.code AS code
        FROM stop_point sp
        JOIN stop_point_line spl ON spl.stopPointRef = sp.stopPointRef
        JOIN line l ON l.lineRef = spl.lineRef
        WHERE sp.areaRef IN (:areaRefs)
        """,
    )
    abstract suspend fun linesOfAreas(areaRefs: List<String>): List<AreaLineRow>

    @Transaction
    @Query("SELECT * FROM stop_point WHERE areaRef IN (:areaRefs) ORDER BY areaRef, stopPointRef")
    abstract suspend fun stopPointsOfAreas(areaRefs: List<String>): List<StopPointWithLines>

    @Query("SELECT * FROM line ORDER BY code, lineRef")
    abstract suspend fun allLines(): List<LineEntity>

    /** Lignes desservant au moins un arrêt physique (voie « par ligne » de E2). */
    @Query(
        """
        SELECT * FROM line l
        WHERE EXISTS (SELECT 1 FROM stop_point_line spl WHERE spl.lineRef = l.lineRef)
        ORDER BY l.code, l.lineRef
        """,
    )
    abstract suspend fun linesWithStops(): List<LineEntity>

    /** Arrêts physiques desservis par la ligne (les deux sens mélangés : le référentiel ne les distingue pas). */
    @Query(
        """
        SELECT sp.* FROM stop_point sp
        JOIN stop_point_line spl ON spl.stopPointRef = sp.stopPointRef
        WHERE spl.lineRef = :lineRef
        ORDER BY sp.name, sp.stopPointRef
        """,
    )
    abstract suspend fun stopsOfLine(lineRef: String): List<StopPointEntity>

    @Transaction
    @Query("SELECT * FROM line WHERE lineRef = :lineRef")
    abstract suspend fun getLineWithDirections(lineRef: String): LineWithDirections?

    @Query("SELECT * FROM line_direction WHERE lineRef = :lineRef ORDER BY directionRef")
    abstract suspend fun directionsOfLine(lineRef: String): List<LineDirectionEntity>
}
