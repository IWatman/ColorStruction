package com.colorstruction.mixing

import com.colorstruction.color.DeltaE
import com.colorstruction.color.Lab
import com.colorstruction.color.Rgb
import java.util.PriorityQueue

/**
 * Finds mixing recipes that reproduce a target color from a palette.
 *
 * For ordinary palettes, sets of up to three paints are searched exhaustively and each gets its
 * weights optimized with [WeightOptimizer]. Large palettes still test every single paint, then
 * screen beam extensions using a few spectral probes before optimizing a fixed-size shortlist.
 * For either search, sets bigger than three are only explored when still far from the target.
 *
 * In [PaletteType.WATERCOLOR] mode a virtual water component (paper white) is an extra optional
 * component of every combination and never counts towards the component cap. Opaque palettes
 * never contain water.
 *
 * The solver is stateless apart from the cached paint spectra, so one instance can serve many
 * targets; [solve] is safe to call from a background thread.
 *
 * @param paints the palette; an empty list makes [solve] return an empty list.
 * @param paletteType decides whether water may be used to lighten a mixture.
 */
class RecipeSolver(
    val paints: List<SolverPaint>,
    val paletteType: PaletteType,
) {
    private val palette = PaletteSpectra(paints, paletteType)

    /**
     * Searches for the best recipes for [target].
     *
     * @param target the color to reproduce.
     * @param maxComponents cap on the number of paints; clamped to 1..5 (water excluded).
     * @param resultCount how many recipes to return at most.
     * @param isCancelled polled between combinations; when it returns `true` the search stops and
     *   the best recipes found so far are ranked and returned, without throwing.
     * @return recipes sorted best first, with distinct paint sets and no recipe whose paints are
     *   a strict superset of an earlier one; empty when the palette is empty.
     */
    fun solve(
        target: Rgb,
        maxComponents: Int = 3,
        resultCount: Int = 5,
        isCancelled: () -> Boolean = { false },
    ): List<Recipe> {
        if (paints.isEmpty() || resultCount <= 0) return emptyList()
        val paintCap = maxComponents.coerceIn(1, MAX_COMPONENTS)
        val targetLab = target.toLab()
        val largePalette = paints.size > EXHAUSTIVE_PALETTE_LIMIT
        val exhaustiveMax = if (largePalette) 1 else minOf(EXHAUSTIVE_SIZE, paintCap)
        val perSize = Array(paintCap + 1) { ArrayList<Candidate>() }

        var cancelled = false
        for (size in 1..exhaustiveMax) {
            forEachCombination(paints.size, size) { combo ->
                if (isCancelled()) {
                    cancelled = true
                    false
                } else {
                    perSize[size].add(optimize(combo, targetLab, null))
                    true
                }
            }
            if (cancelled) break
        }

        if (!cancelled && paintCap > exhaustiveMax) {
            beamSearch(perSize, exhaustiveMax, paintCap, targetLab, largePalette, isCancelled)
        }

        return rankRecipes(perSize.flatMap { it }, palette, targetLab, resultCount)
    }

    /**
     * Recomputes the result and the color difference of [recipe] with new [weights].
     *
     * Used by the UI after rounding the proportions: the components and their order stay the
     * same, only the shares change. Weights are normalized to sum to 1.
     *
     * @param target the color the recipe is designed for; its Lab is needed for ΔE.
     * @param weights one weight per component, in [Recipe.components] order.
     */
    fun evaluate(target: Rgb, recipe: Recipe, weights: List<Double>): Recipe {
        val components = recipe.components
        require(weights.size == components.size) {
            "Got ${weights.size} weights for ${components.size} components"
        }
        val normalized = normalizeWeights(weights)
        val mix = palette.componentKernel(components)
            .mix(DoubleArray(components.size) { normalized[it] })
        return recipe.copy(
            components = components.mapIndexed { index, component ->
                component.copy(weight = normalized[index])
            },
            result = mix.rgb,
            deltaE = DeltaE.ciede2000(mix.lab, target.toLab()),
        )
    }

    /**
     * Extends the best combinations one paint at a time. Sorted combinations are deduplicated
     * before screening or optimization, so multiple paths cannot fill the beam with one set.
     */
    private fun beamSearch(
        perSize: Array<ArrayList<Candidate>>,
        exhaustiveMax: Int,
        paintCap: Int,
        targetLab: Lab,
        screen: Boolean,
        isCancelled: () -> Boolean,
    ) {
        var bestDeltaE = (1..exhaustiveMax).minOf { size ->
            perSize[size].minOfOrNull { it.deltaE } ?: Double.POSITIVE_INFINITY
        }
        val ranked = perSize[exhaustiveMax].sortedBy { it.deltaE }
        var frontier = if (screen) {
            val singles = perSize[1]
            diversePaintIndices(
                ranked = ranked.map { it.combo.single() },
                colors = paints.map { it.color.toLab() },
                preferredCount = BEAM_WIDTH / 2,
                limit = BEAM_WIDTH,
            ).map { singles[it] }
        } else {
            ranked.take(BEAM_WIDTH)
        }
        for (size in exhaustiveMax + 1..paintCap) {
            if (size > EXHAUSTIVE_SIZE && bestDeltaE < BEAM_TRIGGER_DELTA_E) break
            val seen = HashSet<List<Int>>()
            val next = perSize[size]
            val shortlist = PriorityQueue(PROBE_LIMIT, PROBE_ORDER.reversed())
            for (parent in frontier) {
                for (paint in paints.indices) {
                    if (parent.combo.contains(paint)) continue
                    val combo = insertSorted(parent.combo, paint)
                    if (!seen.add(combo.toList())) continue
                    if (isCancelled()) return
                    if (screen) {
                        val probe = screenChild(parent, combo, paint, targetLab, seen.size)
                        if (shortlist.size < PROBE_LIMIT) {
                            shortlist.add(probe)
                        } else if (PROBE_ORDER.compare(probe, shortlist.peek()) < 0) {
                            shortlist.remove()
                            shortlist.add(probe)
                        }
                    } else {
                        next.add(optimize(combo, targetLab, warmStart(parent, combo, paint)))
                    }
                }
            }
            if (screen) {
                for (probe in shortlist.sortedWith(PROBE_ORDER)) {
                    if (isCancelled()) return
                    next.add(optimize(probe.combo, targetLab, probe.weights))
                }
            }
            if (next.isEmpty()) break
            next.sortBy { it.deltaE }
            frontier = next.take(BEAM_WIDTH)
            if (size <= EXHAUSTIVE_SIZE) bestDeltaE = minOf(bestDeltaE, next.first().deltaE)
            if (!screen) next.subList(frontier.size, next.size).clear()
        }
    }

    /** Quickly scores an extension at a few mixing ratios, retaining the best starting weights. */
    private fun screenChild(parent: Candidate, combo: IntArray, paint: Int, targetLab: Lab, order: Int): Probe {
        val kernel = palette.paintKernel(combo.toList())
        val inserted = combo.binarySearch(paint)
        val base = warmStart(parent, combo, paint, newShare = 0.0)
        val weights = DoubleArray(base.size)
        val bestWeights = DoubleArray(base.size)
        var best = Double.POSITIVE_INFINITY
        for (share in PROBE_SHARES) {
            for (index in base.indices) weights[index] = base[index] * (1.0 - share)
            weights[inserted] = share
            val deltaE = kernel.deltaE(weights, targetLab)
            if (deltaE < best) {
                best = deltaE
                weights.copyInto(bestWeights)
            }
        }
        return Probe(combo, bestWeights, best, order)
    }

    /** Optimizes the weights of one paint combination. */
    private fun optimize(combo: IntArray, targetLab: Lab, warmStart: DoubleArray?): Candidate {
        val kernel = palette.paintKernel(combo.toList())
        val weights = WeightOptimizer.optimize(kernel, targetLab, warmStart)
        return Candidate(combo.copyOf(), weights, kernel.deltaE(weights, targetLab))
    }

    /** Parent weights scaled down, the new paint getting its share — a good beam start point. */
    private fun warmStart(
        parent: Candidate,
        combo: IntArray,
        newPaint: Int,
        newShare: Double = 1.0 / (combo.size + if (palette.hasWater) 1 else 0),
    ): DoubleArray {
        val size = combo.size + if (palette.hasWater) 1 else 0
        val scale = 1.0 - newShare
        val weights = DoubleArray(size)

        var parentPosition = 0
        for (position in combo.indices) {
            if (combo[position] == newPaint) {
                weights[position] = newShare
                continue
            }
            while (parentPosition < parent.combo.size &&
                parent.combo[parentPosition] != combo[position]
            ) {
                parentPosition++
            }
            if (parentPosition < parent.combo.size) {
                weights[position] = parent.weights[parentPosition] * scale
            }
            parentPosition++
        }
        if (palette.hasWater) weights[combo.size] = parent.weights[parent.combo.size] * scale
        return weights
    }

    /** Inserts [paint] into the ascending [combo], keeping it ascending. */
    private fun insertSorted(combo: IntArray, paint: Int): IntArray {
        val result = IntArray(combo.size + 1)
        var source = 0
        var inserted = false
        for (position in result.indices) {
            result[position] = when {
                source == combo.size -> paint
                !inserted && paint < combo[source] -> {
                    inserted = true
                    paint
                }
                else -> combo[source++]
            }
        }
        return result
    }

    /** Non-negative weights rescaled to sum to 1 (an even split when nothing is positive). */
    private fun normalizeWeights(weights: List<Double>): List<Double> {
        val sanitized = weights.map { if (it.isFinite() && it > 0.0) it else 0.0 }
        val total = sanitized.sum()
        return if (total > 0.0) sanitized.map { it / total } else List(weights.size) { 1.0 / weights.size }
    }

    private class Probe(val combo: IntArray, val weights: DoubleArray, val deltaE: Double, val order: Int)

    private companion object {
        /** Hard cap on paints per recipe. */
        const val MAX_COMPONENTS = 5

        /** Combinations up to this size are searched exhaustively. */
        const val EXHAUSTIVE_SIZE = 3

        /** Above this many paints, cubic enumeration is replaced with screened extensions. */
        const val EXHAUSTIVE_PALETTE_LIMIT = 32

        /** Beam search only runs when the exhaustive search is this far from the target. */
        const val BEAM_TRIGGER_DELTA_E = 2.0

        /** Combinations kept alive per beam level. */
        const val BEAM_WIDTH = 20

        /** Maximum full optimizations at each mixed-paint level for a large palette. */
        const val PROBE_LIMIT = 96
        val PROBE_SHARES = doubleArrayOf(0.1, 0.3, 0.55, 0.8)
        val PROBE_ORDER = compareBy<Probe> { it.deltaE }.thenBy { it.order }
    }
}
