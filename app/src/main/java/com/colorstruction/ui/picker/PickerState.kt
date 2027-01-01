package com.colorstruction.ui.picker

import androidx.compose.runtime.saveable.listSaver
import com.colorstruction.color.Hsv
import com.colorstruction.color.Rgb
import com.colorstruction.color.hsvToRgb
import com.colorstruction.color.rgbToHsv

private const val FULL_TURN = 360.0
private const val MAX_HEX_LENGTH = 7
private val HEX_INPUT = Regex("^#?[0-9a-fA-F]*$")

/** The last valid color and, when editing HEX, the exact text displayed in its field. */
internal data class PickerDraft(
    val hsv: Hsv,
    val hexEdit: String? = null,
) {
    val color: Rgb get() = hsvToRgb(hsv)
    val canConfirm: Boolean get() = hexEdit == null || Rgb.parseHex(hexEdit) != null

    fun withHsv(value: Hsv): PickerDraft = PickerDraft(value)

    fun withRgb(value: Rgb): PickerDraft = withHsv(value.toHsvKeepingHue(hsv.h))

    fun withHexInput(raw: String): PickerDraft {
        val text = raw.filter { it != ' ' }
        if (text.length > MAX_HEX_LENGTH || !HEX_INPUT.matches(text)) return this

        val parsed = Rgb.parseHex(text)
        return copy(hsv = parsed?.toHsvKeepingHue(hsv.h) ?: hsv, hexEdit = text)
    }

    fun confirmationColor(): Rgb? = color.takeIf { canConfirm }
}

internal val PickerDraftSaver = listSaver<PickerDraft, Any?>(
    save = { listOf(it.hsv.h, it.hsv.s, it.hsv.v, it.hexEdit) },
    restore = {
        PickerDraft(Hsv(it[0] as Double, it[1] as Double, it[2] as Double), it[3] as String?)
    },
)

/** Wraps [hue] in degrees into the range `[0, 360)`. */
fun normalizeHue(hue: Double): Double {
    val wrapped = hue % FULL_TURN
    return if (wrapped < 0.0) wrapped + FULL_TURN else wrapped
}

/**
 * Converts this color to [Hsv] while keeping [previousHue] when the color itself carries no
 * hue information.
 *
 * `rgb -> hsv` reports hue 0 for black, white and every gray (saturation 0), so a picker that
 * derives its hue from the color would jump to red whenever the user drags the saturation or
 * value to zero. Reusing the previous hue keeps the wheel marker stable.
 *
 * @param previousHue hue in degrees to keep for achromatic colors; wrapped into `[0, 360)`
 */
fun Rgb.toHsvKeepingHue(previousHue: Double): Hsv {
    val hsv = rgbToHsv(this)
    return if (hsv.s == 0.0) {
        Hsv(normalizeHue(previousHue), 0.0, hsv.v)
    } else {
        hsv
    }
}
