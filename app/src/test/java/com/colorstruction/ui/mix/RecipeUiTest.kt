package com.colorstruction.ui.mix

import com.colorstruction.color.DeltaE
import com.colorstruction.color.Rgb
import com.colorstruction.color.rgbMix
import com.colorstruction.data.RatioFormat
import com.colorstruction.mixing.PaletteType
import com.colorstruction.mixing.Recipe
import com.colorstruction.mixing.RecipeComponent
import com.colorstruction.mixing.RecipeSolver
import com.colorstruction.mixing.SolverPaint
import org.junit.Assert.assertEquals
import org.junit.Test

class RecipeUiTest {
    private val paints = listOf(
        SolverPaint(1, "Blue", Rgb(0.1, 0.2, 0.8)),
        SolverPaint(2, "Yellow", Rgb(0.9, 0.8, 0.1)),
        SolverPaint(3, "Red", Rgb(0.8, 0.1, 0.2)),
    )
    private val target = Rgb(0.4, 0.5, 0.6)
    private val solver = RecipeSolver(paints, PaletteType.OPAQUE)
    private val recipe = Recipe(
        paints.zip(listOf(0.55, 0.3, 0.15)) { paint, weight ->
            RecipeComponent(paint, isWater = false, weight)
        },
        target,
        0.0,
    )

    @Test
    fun amountLabelsSwatchesRgbComparisonAndFavoriteUseTheSameQuantizedShares() {
        val amounts = listOf(0.5, 0.5, 0.0)
        val ui = recipeUi(recipe, target, RatioFormat.AMOUNT, solver, totalAmount = 1, showRgbComparison = true)
        val expected = solver.evaluate(target, recipe, amounts)
        val rgb = rgbMix(paints.zip(amounts) { paint, weight -> paint.color to weight })

        assertEquals(amounts, ui.displayWeights)
        assertEquals(listOf("0.5", "0.5", "0"), ui.componentLabels)
        assertEquals("0.5 / 0.5 / 0", ui.proportionsText)
        assertEquals(expected.result, ui.roundedResult)
        assertEquals(expected.deltaE, ui.roundedDeltaE, 0.0)
        assertEquals(rgb, ui.rgbResult)
        assertEquals(DeltaE.ciede2000(rgb.toLab(), target.toLab()), requireNotNull(ui.rgbDeltaE), 0.0)
        assertEquals(recipe.favoriteKey(target.toArgbInt(), amounts), ui.favoriteKey)
    }

    @Test
    fun displayedAmountsSumToRequestedOddCoarseTotal() {
        val ui = recipeUi(recipe, target, RatioFormat.AMOUNT, solver, totalAmount = 1001)

        assertEquals(listOf(551.0, 300.0, 150.0), ui.displayWeights)
        assertEquals(1001, ui.componentLabels.sumOf(String::toInt))
    }
}
