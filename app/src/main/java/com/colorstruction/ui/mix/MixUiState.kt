package com.colorstruction.ui.mix

import com.colorstruction.color.DeltaE
import com.colorstruction.color.Rgb
import com.colorstruction.color.rgbMix
import com.colorstruction.data.Palette
import com.colorstruction.data.RatioFormat
import com.colorstruction.data.SettingsRepository
import com.colorstruction.mixing.Accuracy
import com.colorstruction.mixing.Amounts
import com.colorstruction.mixing.Proportions
import com.colorstruction.mixing.Recipe
import com.colorstruction.mixing.RecipeSolver
import com.colorstruction.mixing.accuracyOf

/**
 * One recipe of the mix screen.
 *
 * @property displayWeights the shares shown to the user (parts, percents or millilitres).
 * @property componentLabels those shares as ready-to-show text (`1½`, `35%`, `12.5 ml`).
 * @property proportionsText those shares as text, in component order.
 * @property roundedResult color of the mix with the rounded shares.
 * @property roundedDeltaE color difference of [roundedResult] to the target.
 * @property rgbResult color that simply averaging the paint RGB values would give, or `null`
 *   when the learning mode is off.
 * @property rgbDeltaE color difference of [rgbResult] to the target, or `null` when off.
 * @property favoriteKey identity used to tell whether this exact recipe is already saved.
 */
data class RecipeUi(
    val recipe: Recipe,
    val displayWeights: List<Double>,
    val componentLabels: List<String>,
    val proportionsText: String,
    val roundedResult: Rgb,
    val roundedDeltaE: Double,
    val accuracy: Accuracy,
    val favoriteKey: String,
    val rgbResult: Rgb? = null,
    val rgbDeltaE: Double? = null,
)

/** Snapshot of the mix screen: target, palette summary and the solved recipes. */
data class MixUiState(
    val target: Rgb,
    val palette: Palette? = null,
    val paintCount: Int = 0,
    val maxComponents: Int = SettingsRepository.DEFAULT_MAX_COMPONENTS,
    val ratioFormat: RatioFormat = RatioFormat.PARTS,
    val totalAmount: Int = SettingsRepository.DEFAULT_TOTAL_AMOUNT,
    val isSolving: Boolean = false,
    val showRgbComparison: Boolean = false,
    val recipes: List<RecipeUi> = emptyList(),
    val recentColors: List<Int> = emptyList(),
    val savedRecipeKeys: Set<String> = emptySet(),
)

/**
 * Rounds [recipe]'s weights into display proportions and re-evaluates the mix with them.
 *
 * @param totalAmount total volume in millilitres, used by [RatioFormat.AMOUNT].
 * @param showRgbComparison whether to compute the naive RGB mixing comparison.
 * @param amountLabel formats one amount; the card adds the localized unit.
 */
fun recipeUi(
    recipe: Recipe,
    target: Rgb,
    ratioFormat: RatioFormat,
    solver: RecipeSolver,
    totalAmount: Int = SettingsRepository.DEFAULT_TOTAL_AMOUNT,
    showRgbComparison: Boolean = false,
    amountLabel: (Double) -> String = { Amounts.formatAmount(it) },
): RecipeUi {
    val weights = recipe.components.map { it.weight }
    val displayWeights = when (ratioFormat) {
        RatioFormat.AMOUNT -> {
            val total = totalAmount.toDouble()
            // Round directly to what can be measured, rather than rounding to parts first.
            Amounts.amounts(weights, total, Amounts.amountStep(total))
        }
        RatioFormat.PARTS, RatioFormat.PERCENT -> {
            // Prefer the simplest parts candidate within half a ΔE of the unrounded recipe.
            val parts = Proportions.partsCandidates(weights).take(Proportions.MAX_CANDIDATES)
                .let { candidates ->
                    Proportions.chooseParts(candidates, recipe.deltaE) { candidate ->
                        solver.evaluate(target, recipe, candidate).deltaE
                    }
                } ?: Proportions.toParts(weights)
            if (ratioFormat == RatioFormat.PARTS) {
                parts
            } else {
                Proportions.toPercents(parts).map { it.toDouble() }
            }
        }
    }
    val componentLabels = when (ratioFormat) {
        RatioFormat.PARTS -> displayWeights.map { Proportions.formatPart(it) }
        RatioFormat.PERCENT -> displayWeights.map { "${it.toInt()}%" }
        RatioFormat.AMOUNT -> displayWeights.map(amountLabel)
    }
    val proportionsText = componentLabels.joinToString(if (ratioFormat == RatioFormat.PARTS) " : " else " / ")
    val rounded = solver.evaluate(target, recipe, displayWeights)
    // Naive RGB mixing: average the paint colors (water counts as white) with the displayed
    // shares, so the user can see why screen colors do not mix like paint.
    val rgbResult = if (showRgbComparison) {
        rgbMix(
            recipe.components.mapIndexed { index, component ->
                (component.paint?.color ?: Rgb.WHITE) to displayWeights.getOrElse(index) { 0.0 }
            },
        )
    } else {
        null
    }
    return RecipeUi(
        recipe = recipe,
        displayWeights = displayWeights,
        componentLabels = componentLabels,
        proportionsText = proportionsText,
        roundedResult = rounded.result,
        roundedDeltaE = rounded.deltaE,
        accuracy = accuracyOf(rounded.deltaE),
        favoriteKey = recipe.favoriteKey(target.toArgbInt(), displayWeights),
        rgbResult = rgbResult,
        rgbDeltaE = rgbResult?.let { DeltaE.ciede2000(it.toLab(), target.toLab()) },
    )
}
