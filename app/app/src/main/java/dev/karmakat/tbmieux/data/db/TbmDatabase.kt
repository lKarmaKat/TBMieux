package dev.karmakat.tbmieux.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Base locale. Version 1 = référentiels (lignes, arrêts). Les tables Favorite, DepartureCache,
 * AlertCache et WidgetConfig seront ajoutées par des migrations explicites dans leurs tranches :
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
    ],
    version = 1,
    exportSchema = true,
)
abstract class TbmDatabase : RoomDatabase() {
    abstract fun referentielDao(): ReferentielDao

    companion object {
        const val NAME = "tbmieux.db"

        /** Migrations successives, à compléter à chaque changement de version du schéma. */
        val MIGRATIONS: Array<androidx.room.migration.Migration> = emptyArray()

        fun create(context: Context): TbmDatabase =
            Room.databaseBuilder(context.applicationContext, TbmDatabase::class.java, NAME)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
