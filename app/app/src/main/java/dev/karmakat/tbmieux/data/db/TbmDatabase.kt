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
 * Base locale. Version 1 = référentiels (lignes, arrêts) ; version 2 = table des favoris (S2) ;
 * version 3 = cache des passages (S3).
 * Les tables AlertCache et WidgetConfig seront ajoutées par des migrations explicites dans leurs tranches :
 * jamais de `fallbackToDestructiveMigration` (les favoris de l'utilisateur ne doivent pas être perdus).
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
    ],
    version = TbmDatabase.VERSION,
    exportSchema = true,
)
abstract class TbmDatabase : RoomDatabase() {
    abstract fun referentielDao(): ReferentielDao

    abstract fun favoriteDao(): FavoriteDao

    abstract fun departureCacheDao(): DepartureCacheDao

    companion object {
        const val NAME = "tbmieux.db"

        /** Doit être égale à `version` de [Database]. */
        const val VERSION = 3

        /** Migrations successives, à compléter à chaque changement de version du schéma. */
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3)

        fun create(context: Context): TbmDatabase =
            Room.databaseBuilder(context.applicationContext, TbmDatabase::class.java, NAME)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
