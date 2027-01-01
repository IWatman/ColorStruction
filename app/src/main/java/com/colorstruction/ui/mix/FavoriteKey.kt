package com.colorstruction.ui.mix

import com.colorstruction.color.Rgb
import com.colorstruction.data.FavoriteComponent
import com.colorstruction.data.FavoriteRecipe
import com.colorstruction.mixing.Recipe
import kotlin.math.roundToInt

/** Scale used to turn share ratios into stable integers. */
private const val KEY_SCALE = 1_000_000.0

/** Order-independent identity, keeping each name, color and normalized share together. */
private fun favoriteKey(targetArgb: Int, components: List<FavoriteComponent>): String {
    val total = components.sumOf { it.weight }.takeIf { it > 0.0 } ?: 1.0
    val entries = components.map {
        val share = ((it.weight / total) * KEY_SCALE).roundToInt()
        if (it.isWater) "W:$share" else "P:${it.paintName.length}:${it.paintName}:${it.color.toArgbInt()}:$share"
    }
    return "$targetArgb|${entries.sorted().joinToString("|")}"
}

/** Key of a stored favorite. */
fun FavoriteRecipe.favoriteKey(): String = favoriteKey(target.toArgbInt(), components)

/** Key of a recipe with the shares shown by the UI. */
internal fun Recipe.favoriteKey(targetArgb: Int, weights: List<Double>): String =
    favoriteKey(targetArgb, components.mapIndexed { index, component ->
        val paint = component.paint
        FavoriteComponent(paint?.name.orEmpty(), paint?.color ?: Rgb.WHITE, component.isWater, weights[index])
    })
