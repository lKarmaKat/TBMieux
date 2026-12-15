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
 * Base locale. Version 1 = référentiels (lignes, arrêts) ; version 2 = table des favoris (S2).
 * Les tables DepartureCache, AlertCache et WidgetConfig seront ajoutées par des migrations explicites dans leurs tranches :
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
    ],
    version = 2,
    exportSchema = true,
)
abstract class TbmDatabase : RoomDatabase() {
    abstract fun referentielDao(): ReferentielDao

    abstract fun favoriteDao(): FavoriteDao

    companion object {
        const val NAME = "tbmieux.db"

        /** Migrations successives, à compléter à chaque changement de version du schéma. */
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2)

        fun create(context: Context): TbmDatabase =
            Room.databaseBuilder(context.applicationContext, TbmDatabase::class.java, NAME)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
