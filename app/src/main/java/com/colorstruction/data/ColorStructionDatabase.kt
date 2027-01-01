package com.colorstruction.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * The app database: palettes with their paints, saved recipes and color schemes.
 *
 * Schema JSON is exported to `app/schemas` (see the `room.schemaLocation` KSP argument) and is
 * committed to the repository, which lets later versions be tested for migrations.
 *
 * Version history: 1 = palettes and paints; 2 adds favorites; 3 adds the favorite prediction and dose total.
 * Version 4 adds saved color schemes independently of recipe favorites.
 */
@Database(
    entities = [
        PaletteEntity::class,
        PaintEntity::class,
        FavoriteRecipeEntity::class,
        FavoriteComponentEntity::class,
        FavoriteSchemeEntity::class,
    ],
    version = 4,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
    ],
)
abstract class ColorStructionDatabase : RoomDatabase() {

    /** Access to palette rows. */
    abstract fun paletteDao(): PaletteDao

    /** Access to paint rows. */
    abstract fun paintDao(): PaintDao

    /** Access to saved favorite recipes. */
    abstract fun favoriteDao(): FavoriteDao

    abstract fun favoriteSchemeDao(): FavoriteSchemeDao

    companion object {
        /** File name of the on-device database. */
        const val NAME: String = "colorstruction.db"

        /** Opens the on-device database stored in the app's private storage. */
        fun create(context: Context): ColorStructionDatabase = Room.databaseBuilder(
            context.applicationContext,
            ColorStructionDatabase::class.java,
            NAME,
        ).build()
    }
}
