package com.colorstruction.data

import android.app.Application
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Migration tests for [ColorStructionDatabase].
 *
 * The exported schemas are merged into the debug assets (`sourceSets` in `app/build.gradle.kts`),
 * which lets [MigrationTestHelper] find them when running under Robolectric.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class FavoriteMigrationTest {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        ColorStructionDatabase::class.java,
    )

    @Test
    fun migrate1To2KeepsPalettesAndPaintsAndAddsFavoriteTables() {
        helper.createDatabase(TEST_DB, 1).use { db ->
            db.execSQL(
                "INSERT INTO palette (id, name, type, createdAt) " +
                    "VALUES (1, 'Acrylic', 'OPAQUE', 11)",
            )
            db.execSQL(
                "INSERT INTO paint (id, paletteId, name, colorArgb, tintingStrength, note, " +
                    "sortOrder) VALUES (1, 1, 'Ultramarine', $ULTRAMARINE, 1.5, NULL, 0)",
            )
        }

        helper.runMigrationsAndValidate(TEST_DB, 2, true).use { db ->
            db.query("SELECT name, type FROM palette WHERE id = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Acrylic", cursor.getString(0))
                assertEquals("OPAQUE", cursor.getString(1))
            }
            db.query("SELECT name, colorArgb FROM paint WHERE id = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Ultramarine", cursor.getString(0))
                assertEquals(ULTRAMARINE, cursor.getInt(1))
            }

            // The new tables exist and are usable after the auto migration.
            db.execSQL(
                "INSERT INTO favorite_recipe (id, targetArgb, paletteName, deltaE, createdAt, note) " +
                    "VALUES (1, $ULTRAMARINE, 'Acrylic', 1.5, 99, NULL)",
            )
            db.execSQL(
                "INSERT INTO favorite_component (id, favoriteId, position, paintName, colorArgb, " +
                    "isWater, weight) VALUES (1, 1, 0, 'Ultramarine', $ULTRAMARINE, 0, 1.0)",
            )
            db.query("SELECT COUNT(*) FROM favorite_component WHERE favoriteId = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
        }
    }

    @Test
    fun migrate2To3KeepsExistingFavoritesWithoutInventingPredictions() {
        val name = "favorite-prediction-migration.db"
        helper.createDatabase(name, 2).use { db ->
            db.execSQL(
                "INSERT INTO favorite_recipe (id, targetArgb, paletteName, deltaE, createdAt, note) " +
                    "VALUES (1, $ULTRAMARINE, 'Acrylic', 1.5, 99, NULL)",
            )
            db.execSQL(
                "INSERT INTO favorite_component (id, favoriteId, position, paintName, colorArgb, " +
                    "isWater, weight) VALUES (1, 1, 0, 'Ultramarine', $ULTRAMARINE, 0, 1.0)",
            )
        }

        helper.runMigrationsAndValidate(name, 3, true).use { db ->
            db.query(
                "SELECT targetArgb, resultArgb, totalAmountMl, paintName FROM favorite_recipe " +
                    "JOIN favorite_component ON favorite_recipe.id = favorite_component.favoriteId",
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(ULTRAMARINE, cursor.getInt(0))
                assertTrue(cursor.isNull(1))
                assertTrue(cursor.isNull(2))
                assertEquals("Ultramarine", cursor.getString(3))
            }
        }
    }

    @Test
    fun migrate3To4AddsSchemesAndKeepsRecipes() {
        val name = "scheme-migration.db"
        helper.createDatabase(name, 3).use { db ->
            db.execSQL(
                "INSERT INTO favorite_recipe (id, targetArgb, paletteName, deltaE, createdAt, resultArgb, totalAmountMl) " +
                    "VALUES (1, $ULTRAMARINE, 'Acrylic', 1.5, 99, $ULTRAMARINE, 75)",
            )
        }
        helper.runMigrationsAndValidate(name, 4, true).use { db ->
            db.query("SELECT resultArgb, totalAmountMl FROM favorite_recipe WHERE id = 1").use {
                assertTrue(it.moveToFirst())
                assertEquals(ULTRAMARINE, it.getInt(0))
                assertEquals(75, it.getInt(1))
            }
            db.query("SELECT COUNT(*) FROM favorite_scheme").use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
            }
        }
    }

    private companion object {
        const val TEST_DB = "migration-test.db"
        val ULTRAMARINE = 0xFF002185.toInt()
    }
}
