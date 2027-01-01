package com.colorstruction.mixing

import kotlin.math.exp
import kotlin.math.ln

/** Smallest addition the correction search may propose, in parts per 1 part of the batch. */
internal const val SEARCH_MIN = 0.005

/** Largest addition the correction search may propose, in parts per 1 part of the batch. */
internal const val SEARCH_MAX = 1.0

/** Bracket width (in amount, not in log space) at which the golden-section refinement stops. */
private const val SEARCH_TOLERANCE = 1e-4

/** Grid points per axis of the coarse two-dimensional scan. */
private const val GRID_POINTS = 10

/** Alternating refinement rounds of [minimize2d]. */
private const val REFINE_ROUNDS = 3

/** Grid points per axis used by [minimize1d] inside the [minimize2d] refinement. */
private const val REFINE_POINTS = 8

/** 1/phi, the golden-section shrinking factor. */
private const val INV_PHI = 0.6180339887498949

/**
 * Minimizes `cost(a)` for `a` in `[lo, hi]`.
 *
 * A coarse scan over [points] amounts spaced evenly in log space picks the best sample; the
 * golden-section search then refines, in log space, the bracket formed by the neighbours of that
 * sample until the bracket is narrower than [SEARCH_TOLERANCE] in `a`.
 *
 * @return the amount with the lowest cost found, within `[lo, hi]`.
 */
internal fun minimize1d(
    lo: Double = SEARCH_MIN,
    hi: Double = SEARCH_MAX,
    points: Int = 24,
    cost: (Double) -> Double,
): Double {
    val low = lo.coerceIn(SEARCH_MIN, SEARCH_MAX)
    val high = hi.coerceIn(SEARCH_MIN, SEARCH_MAX)
    if (high <= low) return low

    val count = points.coerceAtLeast(2)
    val logLo = ln(low)
    val step = (ln(high) - logLo) / (count - 1)
    fun costAtLog(value: Double): Double = cost(exp(value).coerceIn(low, high))

    var bestIndex = 0
    var bestCost = Double.MAX_VALUE
    var bestAmount = low
    for (index in 0 until count) {
        val amount = when (index) {
            0 -> low
            count - 1 -> high
            else -> exp(logLo + step * index).coerceIn(low, high)
        }
        val value = cost(amount)
        if (value < bestCost) {
            bestCost = value
            bestIndex = index
            bestAmount = amount
        }
    }

    // Bracket: the samples around the best one, in log space.
    var left = logLo + step * (bestIndex - 1).coerceAtLeast(0)
    var right = logLo + step * (bestIndex + 1).coerceAtMost(count - 1)

    var c = right - INV_PHI * (right - left)
    var d = left + INV_PHI * (right - left)
    var costC = costAtLog(c)
    var costD = costAtLog(d)
    while (exp(right) - exp(left) > SEARCH_TOLERANCE) {
        if (costC <= costD) {
            right = d
            d = c
            costD = costC
            c = right - INV_PHI * (right - left)
            costC = costAtLog(c)
        } else {
            left = c
            c = d
            costC = costD
            d = left + INV_PHI * (right - left)
            costD = costAtLog(d)
        }
    }
    val refined = exp(if (costC <= costD) c else d).coerceIn(low, high)
    return if (minOf(costC, costD) < bestCost) refined else bestAmount
}

/**
 * Minimizes `cost(a, b)` with `a, b >= SEARCH_MIN` and `a + b <= SEARCH_MAX`.
 *
 * A [GRID_POINTS] x [GRID_POINTS] log-spaced grid (pairs with `a + b > SEARCH_MAX` are skipped)
 * finds a starting point; [REFINE_ROUNDS] rounds then alternate [minimize1d] on each coordinate
 * while the other is held fixed, with a bracket around the current best value that shrinks by
 * half (in log space) every round.
 *
 * @return the best feasible pair found.
 */
internal fun minimize2d(cost: (Double, Double) -> Double): Pair<Double, Double> {
    val logLo = ln(SEARCH_MIN)
    val step = (ln(SEARCH_MAX) - logLo) / (GRID_POINTS - 1)

    var bestA = SEARCH_MIN
    var bestB = SEARCH_MIN
    var bestCost = Double.MAX_VALUE
    fun consider(a: Double, b: Double) {
        val value = cost(a, b)
        if (value < bestCost) {
            bestCost = value
            bestA = a
            bestB = b
        }
    }
    for (i in 0 until GRID_POINTS) {
        val a = exp(logLo + step * i).coerceAtLeast(SEARCH_MIN)
        for (j in 0 until GRID_POINTS) {
            val b = exp(logLo + step * j).coerceAtLeast(SEARCH_MIN)
            if (a + b > SEARCH_MAX) continue
            consider(a, b)
        }
    }
    // Sample the budget edge too, since the rectangular log grid rarely lands on it.
    for (i in 0 until GRID_POINTS - 1) {
        val amount = exp(logLo + step * i).coerceAtLeast(SEARCH_MIN)
        val other = SEARCH_MAX - amount
        consider(amount, other)
        consider(other, amount)
    }
    // On the edge, neither coordinate can grow alone; refine both together in that case.
    if (bestA + bestB == SEARCH_MAX) {
        val (lo, hi) = bracket(bestA, step)
        val a = minimize1d(lo, minOf(hi, SEARCH_MAX - SEARCH_MIN), REFINE_POINTS) {
            cost(it, SEARCH_MAX - it)
        }
        consider(a, SEARCH_MAX - a)
    }

    var halfWidth = step / 2.0
    repeat(REFINE_ROUNDS) {
        val (loA, hiA) = bracket(bestA, halfWidth)
        val a = minimize1d(loA, minOf(hiA, SEARCH_MAX - bestB), REFINE_POINTS) { value -> cost(value, bestB) }
        consider(a, bestB)
        val (loB, hiB) = bracket(bestB, halfWidth)
        val b = minimize1d(loB, minOf(hiB, SEARCH_MAX - bestA), REFINE_POINTS) { value -> cost(bestA, value) }
        consider(bestA, b)
        halfWidth /= 2.0
    }
    return bestA to bestB
}

/** `[value / 2^halfWidth, value * 2^halfWidth]`, clamped to the search range. */
private fun bracket(value: Double, halfWidth: Double): Pair<Double, Double> {
    val lo = (value * exp(-halfWidth)).coerceIn(SEARCH_MIN, SEARCH_MAX)
    val hi = (value * exp(halfWidth)).coerceIn(SEARCH_MIN, SEARCH_MAX)
    return lo to hi
}
