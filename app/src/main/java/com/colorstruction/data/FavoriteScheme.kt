package com.colorstruction.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.colorstruction.color.Harmony
import com.colorstruction.color.SchemeDraft
import kotlinx.coroutines.flow.Flow
import kotlin.math.roundToLong

/** Browsing shades does not create another copy of a saved scheme. */
internal fun SchemeDraft.favoriteKey(): String {
    // Ignore floating point noise from rotating the wheel back to its starting point.
    fun normalized(value: Double) = (value * 1_000_000_000).roundToLong()
    return listOf(
        harmony.name, normalized(hue).mod(360_000_000_000L), angle.coerceAtMost(harmony.maxAngle),
        normalized(saturation), normalized(brightness), normalized(contrast),
    ).joinToString(":")
}

@Entity(tableName = "favorite_scheme")
data class FavoriteSchemeEntity(
    @PrimaryKey val schemeKey: String,
    val harmony: String,
    val hue: Double,
    val angle: Int,
    val saturation: Double,
    val brightness: Double,
    val contrast: Double,
    val selectedRow: Int,
    val selectedShade: Int,
    val createdAt: Long,
) {
    internal fun toDraft() = SchemeDraft(
        hue = hue,
        saturation = saturation,
        brightness = brightness,
        harmony = Harmony.valueOf(harmony),
        angle = angle,
        contrast = contrast,
        row = selectedRow,
        shade = selectedShade,
    )
}

internal fun SchemeDraft.toFavoriteScheme(createdAt: Long = System.currentTimeMillis()) = FavoriteSchemeEntity(
    schemeKey = favoriteKey(),
    harmony = harmony.name,
    hue = hue,
    angle = angle,
    saturation = saturation,
    brightness = brightness,
    contrast = contrast,
    selectedRow = row,
    selectedShade = shade,
    createdAt = createdAt,
)

@Dao
interface FavoriteSchemeDao {
    @Query("SELECT * FROM favorite_scheme ORDER BY createdAt DESC, schemeKey")
    fun observeAll(): Flow<List<FavoriteSchemeEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(scheme: FavoriteSchemeEntity): Long

    @Query("DELETE FROM favorite_scheme WHERE schemeKey = :key")
    suspend fun delete(key: String): Int
}
