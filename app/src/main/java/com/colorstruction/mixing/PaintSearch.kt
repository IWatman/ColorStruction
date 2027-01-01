package com.colorstruction.mixing

import com.colorstruction.color.Lab

/** Keep the strongest candidates, then reserve some slots for perceptually different colors. */
internal fun diversePaintIndices(
    ranked: List<Int>,
    colors: List<Lab>,
    preferredCount: Int,
    limit: Int,
): List<Int> {
    val selected = ranked.take(preferredCount).toMutableList()
    if (selected.isEmpty()) return selected
    val remaining = ranked.drop(preferredCount).toMutableList()
    // Farthest-first by nearest Lab neighbor; each selected color updates the distances once.
    val distances = DoubleArray(colors.size) { Double.POSITIVE_INFINITY }
    fun include(index: Int) {
        val color = colors[index]
        for (other in remaining) {
            val dl = color.l - colors[other].l
            val da = color.a - colors[other].a
            val db = color.b - colors[other].b
            distances[other] = minOf(distances[other], dl * dl + da * da + db * db)
        }
    }
    selected.forEach(::include)
    while (selected.size < limit && remaining.isNotEmpty()) {
        val index = remaining.maxBy { distances[it] }
        remaining.remove(index)
        selected += index
        include(index)
    }
    return selected
}
