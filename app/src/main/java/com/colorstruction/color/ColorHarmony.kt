package com.colorstruction.color

import java.io.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt

/** Angles are measured clockwise on the artist's wheel, starting at red. */
internal enum class Harmony(val maxAngle: Int = 0) {
    MONO, COMPLEMENT, TRIAD(60), TETRAD(90), ANALOGOUS(60), ACCENTED(60);

    fun offsets(angle: Int): List<Double> {
        val spread = angle.coerceIn(0, maxAngle).toDouble()
        return when (this) {
            MONO -> listOf(0.0)
            COMPLEMENT -> listOf(0.0, 180.0)
            TRIAD -> listOf(0.0, 180.0 - spread, 180.0 + spread)
            TETRAD -> listOf(0.0, spread, 180.0, 180.0 + spread)
            ANALOGOUS -> listOf(0.0, -spread, spread)
            ACCENTED -> listOf(0.0, -spread, spread, 180.0)
        }
    }
}

// Expand the warm part of the spectrum for a painter's wheel. Interpolate both
// ways so an incoming HEX or eyedropper sample survives the round trip exactly.
private val wheelDegrees = listOf(0.0, 15.0, 45.0, 90.0, 165.0, 180.0, 210.0, 240.0, 270.0, 360.0)
private val hsvDegrees = listOf(0.0, 19.0, 36.0, 60.0, 120.0, 130.0, 186.0, 218.0, 240.0, 360.0)

private fun convertHue(degrees: Double, from: List<Double>, to: List<Double>): Double {
    val hue = degrees.mod(360.0)
    if (hue >= 360.0) return 0.0 // A tiny negative remainder can round up to a full turn.
    val end = from.indexOfFirst { it > hue }
    val start = end - 1
    val fraction = (hue - from[start]) / (from[end] - from[start])
    return to[start] + fraction * (to[end] - to[start])
}

internal fun wheelToHsv(hue: Double): Double = convertHue(hue, wheelDegrees, hsvDegrees)

internal const val BASE_SHADE = 2

/** A selected cell stays attached to its hue and shade while the wheel turns. */
internal data class SchemeDraft(
    val hue: Double,
    val saturation: Double,
    val brightness: Double,
    val harmony: Harmony = Harmony.TETRAD,
    val angle: Int = 30,
    val contrast: Double = 0.55,
    val row: Int = 0,
    val shade: Int = BASE_SHADE,
) : Serializable {
    val offsets get() = harmony.offsets(angle)

    fun withHarmony(mode: Harmony) = copy(
        harmony = mode,
        angle = if (mode.maxAngle == 0) angle else angle.coerceAtMost(mode.maxAngle),
        row = 0,
        shade = BASE_SHADE,
    )

    fun withBase(rgb: Rgb): SchemeDraft {
        val hsv = rgb.toHsv()
        return copy(
            hue = if (hsv.s == 0.0) hue else convertHue(hsv.h, hsvDegrees, wheelDegrees),
            saturation = hsv.s,
            brightness = hsv.v,
            row = 0,
            shade = BASE_SHADE,
        )
    }

    /** The opposite handle rotates the scheme. Other secondary handles change its spread. */
    fun moveHandle(index: Int, degrees: Double): SchemeDraft {
        val offset = offsets[index]
        if (offset == 0.0 || offset == 180.0) return copy(hue = (degrees - offset).mod(360.0))
        val pivot = if (harmony == Harmony.TRIAD || offset > 180.0) 180.0 else 0.0
        val distance = abs((degrees - hue - pivot + 180.0).mod(360.0) - 180.0)
        return copy(angle = distance.roundToInt().coerceIn(5, harmony.maxAngle))
    }

    fun palette(): List<List<Rgb>> = offsets.map { offset ->
        val base = hsvToRgb(Hsv(wheelToHsv(hue + offset), saturation, brightness))
        // Near black or white devote more of the ramp to the side with room to vary.
        val lightSteps = when {
            brightness < 0.12 -> 4
            brightness > 0.88 && saturation < 0.12 -> 0
            else -> 2
        }
        val variants = (lightSteps downTo lightSteps - 4).filter { it != 0 }.map { step ->
            val limit = if (step > 0) Rgb.WHITE else Rgb.BLACK
            val count = if (step > 0) lightSteps else 4 - lightSteps
            val amount = contrast * abs(step) / count
            Rgb(
                base.r + (limit.r - base.r) * amount,
                base.g + (limit.g - base.g) * amount,
                base.b + (limit.b - base.b) * amount,
            )
        }
        variants.toMutableList().apply { add(BASE_SHADE, base) }
    }

    fun selectedColor(): Rgb = palette()[row][shade]

    companion object {
        fun from(rgb: Rgb) = SchemeDraft(0.0, 0.0, 0.0).withBase(rgb)
    }
}
