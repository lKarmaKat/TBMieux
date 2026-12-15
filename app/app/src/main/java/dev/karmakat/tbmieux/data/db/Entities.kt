package dev.karmakat.tbmieux.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "line")
data class LineEntity(
    @PrimaryKey val lineRef: String,
    val code: String,
    val name: String,
)

@Entity(
    tableName = "line_direction",
    primaryKeys = ["lineRef", "directionRef"],
)
data class LineDirectionEntity(
    val lineRef: String,
    val directionRef: String,
    val label: String,
)

@Entity(
    tableName = "stop_area",
    indices = [Index("normalizedName")],
)
data class StopAreaEntity(
    @PrimaryKey val areaRef: String,
    val name: String,
    /** Minuscules et sans accents (voir `normalizeForSearch`). */
    val normalizedName: String,
)

@Entity(
    tableName = "stop_point",
    indices = [Index("areaRef")],
)
data class StopPointEntity(
    @PrimaryKey val stopPointRef: String,
    val areaRef: String?,
    val name: String,
    val latitude: Double,
    val longitude: Double,
)

@Entity(
    tableName = "stop_point_line",
    primaryKeys = ["stopPointRef", "lineRef"],
    indices = [Index("lineRef")],
)
data class StopPointLineEntity(
    val stopPointRef: String,
    val lineRef: String,
)

/** Arrêt physique et ses lignes desservies. */
data class StopPointWithLines(
    @Embedded val stopPoint: StopPointEntity,
    @Relation(
        parentColumn = "stopPointRef",
        entityColumn = "stopPointRef",
    )
    val lineLinks: List<StopPointLineEntity>,
) {
    val lineRefs: List<String> get() = lineLinks.map { it.lineRef }.sorted()
}

/** Ligne et ses directions connues (éventuellement aucune). */
data class LineWithDirections(
    @Embedded val line: LineEntity,
    @Relation(
        parentColumn = "lineRef",
        entityColumn = "lineRef",
    )
    val directions: List<LineDirectionEntity>,
)
