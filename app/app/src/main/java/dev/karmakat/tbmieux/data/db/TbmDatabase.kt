package dev.karmakat.tbmieux.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** 1 -> 2 : ajoute la table des favoris ; les référentiels ne sont pas touchés. Doit rester identique à `schemas/2.json`. */
val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `favorite` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`stopPointRef` TEXT NOT NULL, `lineRef` TEXT NOT NULL, `directionRef` TEXT NOT NULL, " +
                "`stopName` TEXT NOT NULL, `lineCode` TEXT NOT NULL, `directionLabel` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `obsolete` INTEGER NOT NULL)",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_favorite_stopPointRef_lineRef_directionRef` " +
                "ON `favorite` (`stopPointRef`, `lineRef`, `directionRef`)",
        )
    }
}

/**
 * 2 -> 3 : ajoute le cache des passages (`departure_cache`) et les dates d'actualisation par arrêt (`stop_fetch`).
 * Favoris et référentiels ne sont pas touchés. Doit rester identique à `schemas/3.json`.
 */
val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `departure_cache` (`stopPointRef` TEXT NOT NULL, `lineRef` TEXT NOT NULL, " +
                "`directionRef` TEXT NOT NULL, `journeyRef` TEXT NOT NULL, `expectedAt` INTEGER, `aimedAt` INTEGER, " +
                "`directionName` TEXT, PRIMARY KEY(`stopPointRef`, `lineRef`, `directionRef`, `journeyRef`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `stop_fetch` (`stopPointRef` TEXT NOT NULL, `responseAt` INTEGER, " +
                "`fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`stopPointRef`))",
        )
    }
}

/**
 * 3 -> 4 : ajoute le cache des perturbations (`alert_cache`, une ligne par couple message/ligne) et la date de la dernière
 * récupération réussie (`alert_fetch`). Favoris, référentiels et cache des passages ne sont pas touchés.
 * Doit rester identique à `schemas/4.json`.
 */
val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `alert_cache` (`messageId` TEXT NOT NULL, `version` INTEGER NOT NULL, " +
                "`channel` TEXT NOT NULL, `lineRef` TEXT NOT NULL, `shortText` TEXT, `longText` TEXT, " +
                "`validUntil` INTEGER, `fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`messageId`, `lineRef`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `alert_fetch` (`id` INTEGER NOT NULL, `fetchedAt` INTEGER NOT NULL, " +
                "`responseAt` INTEGER, PRIMARY KEY(`id`))",
        )
    }
}

/**
 * 4 -> 5 : ajoute la configuration des widgets (`widget_config`, sans clé étrangère : l'annulation d'une suppression de
 * favori réinsère le même identifiant). Favoris, référentiels et caches ne sont pas touchés. Doit rester identique à `schemas/5.json`.
 */
val MIGRATION_4_5: Migration = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `widget_config` (`appWidgetId` INTEGER NOT NULL, `favoriteId` INTEGER NOT NULL, " +
                "`position` INTEGER NOT NULL, PRIMARY KEY(`appWidgetId`, `favoriteId`))",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_widget_config_appWidgetId` ON `widget_config` (`appWidgetId`)")
    }
}

/**
 * 5 -> 6 : ajoute les trajets (S9a) : `trip`, `trip_itinerary` et `trip_step`, reliées par des clés étrangères ON DELETE CASCADE
 * (supprimer un trajet supprime ses itinéraires puis leurs étapes). Migration purement additive : `favorite`, `widget_config`,
 * les référentiels et les caches ne sont pas touchés. Doit rester identique à `schemas/6.json`.
 */
val MIGRATION_5_6: Migration = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `trip` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL, `rangeDays` INTEGER, `rangeStartMinute` INTEGER, `rangeEndMinute` INTEGER)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `trip_itinerary` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`tripId` INTEGER NOT NULL, `position` INTEGER NOT NULL, " +
                "FOREIGN KEY(`tripId`) REFERENCES `trip`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_itinerary_tripId` ON `trip_itinerary` (`tripId`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `trip_step` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`itineraryId` INTEGER NOT NULL, `position` INTEGER NOT NULL, `lineRef` TEXT NOT NULL, `lineCode` TEXT NOT NULL, " +
                "`boardStopRef` TEXT NOT NULL, `boardStopName` TEXT NOT NULL, `directionRef` TEXT NOT NULL, " +
                "`directionLabel` TEXT NOT NULL, `alightStopRef` TEXT NOT NULL, `alightStopName` TEXT NOT NULL, " +
                "`walkMarginMinutes` INTEGER NOT NULL, " +
                "FOREIGN KEY(`itineraryId`) REFERENCES `trip_itinerary`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_step_itineraryId` ON `trip_step` (`itineraryId`)")
    }
}

/**
 * 6 -> 7 : ajoute le GTFS statique (C1) : `gtfs_route`, `gtfs_stop` (+ index sur `parentRef`) et `gtfs_line_shape`. Migration purement
 * additive : favoris, trajets, widgets, référentiels et caches ne sont pas touchés. Doit rester identique à `schemas/7.json`.
 */
val MIGRATION_6_7: Migration = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `gtfs_route` (`lineRef` TEXT NOT NULL, `routeId` TEXT NOT NULL, `shortName` TEXT NOT NULL, " +
                "`color` TEXT, `textColor` TEXT, `routeType` INTEGER NOT NULL, PRIMARY KEY(`lineRef`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `gtfs_stop` (`stopRef` TEXT NOT NULL, `parentRef` TEXT, `name` TEXT NOT NULL, " +
                "`latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `locationType` INTEGER NOT NULL, `wheelchair` INTEGER NOT NULL, " +
                "PRIMARY KEY(`stopRef`))",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_gtfs_stop_parentRef` ON `gtfs_stop` (`parentRef`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `gtfs_line_shape` (`lineRef` TEXT NOT NULL, `directionRef` TEXT NOT NULL, `headsign` TEXT, " +
                "`pointCount` INTEGER NOT NULL, `polyline` BLOB NOT NULL, PRIMARY KEY(`lineRef`, `directionRef`))",
        )
    }
}

/**
 * Base locale. Version 1 = référentiels (lignes, arrêts) ; version 2 = table des favoris (S2) ;
 * version 3 = cache des passages (S3) ; version 4 = cache des perturbations (S4) ; version 5 = configuration des widgets (S5) ; version 6 = trajets (S9a) ; version 7 = GTFS statique (C1).
 * Jamais de `fallbackToDestructiveMigration` (les favoris de l'utilisateur ne doivent pas être perdus).
 * Les schémas exportés sont versionnés dans `app/app/schemas`.
 */
@Database(
    entities = [
        LineEntity::class,
        LineDirectionEntity::class,
        StopAreaEntity::class,
        StopPointEntity::class,
        StopPointLineEntity::class,
        FavoriteEntity::class,
        DepartureCacheEntity::class,
        StopFetchEntity::class,
        AlertCacheEntity::class,
        AlertFetchEntity::class,
        WidgetConfigEntity::class,
        TripEntity::class,
        TripItineraryEntity::class,
        TripStepEntity::class,
        GtfsRouteEntity::class,
        GtfsStopEntity::class,
        GtfsLineShapeEntity::class,
    ],
    version = TbmDatabase.VERSION,
    exportSchema = true,
)
abstract class TbmDatabase : RoomDatabase() {
    abstract fun referentielDao(): ReferentielDao

    abstract fun favoriteDao(): FavoriteDao

    abstract fun departureCacheDao(): DepartureCacheDao

    abstract fun alertCacheDao(): AlertCacheDao

    abstract fun widgetConfigDao(): WidgetConfigDao

    abstract fun tripDao(): TripDao

    abstract fun gtfsDao(): GtfsDao

    companion object {
        const val NAME = "tbmieux.db"

        /** Doit être égale à `version` de [Database]. */
        const val VERSION = 7

        /** Migrations successives, à compléter à chaque changement de version du schéma. */
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)

        fun create(context: Context): TbmDatabase =
            Room.databaseBuilder(context.applicationContext, TbmDatabase::class.java, NAME)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
