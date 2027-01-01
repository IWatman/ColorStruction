package com.colorstruction.ui.mix

import com.colorstruction.color.Rgb
import com.colorstruction.data.FavoriteComponent
import com.colorstruction.data.FavoriteRecipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FavoriteKeyTest {
    @Test
    fun samePaintNameDoesNotHideDifferentColors() {
        val black = FavoriteComponent("Neutral", Rgb.BLACK, false, 1.0)
        val white = black.copy(color = Rgb.WHITE)
        assertNotEquals(key(black), key(white))
    }

    @Test
    fun orderAndOverallScaleDoNotMatterButSwappingSharesDoes() {
        val black = FavoriteComponent("Black", Rgb.BLACK, false, 3.0)
        val white = FavoriteComponent("White", Rgb.WHITE, false, 1.0)
        assertEquals(key(black, white), key(white.copy(weight = 0.25), black.copy(weight = 0.75)))
        assertNotEquals(key(black, white), key(black.copy(weight = 1.0), white.copy(weight = 3.0)))
    }

    private fun key(vararg components: FavoriteComponent): String = FavoriteRecipe(
        target = Rgb.WHITE,
        paletteName = "Palette",
        deltaE = 0.0,
        createdAt = 0L,
        components = components.toList(),
    ).favoriteKey()
}
