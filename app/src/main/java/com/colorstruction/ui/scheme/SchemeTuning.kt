package com.colorstruction.ui.scheme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.colorstruction.R
import com.colorstruction.color.BASE_SHADE
import com.colorstruction.color.Rgb
import com.colorstruction.color.SchemeDraft
import com.colorstruction.ui.picker.HexField
import kotlin.math.roundToInt

@Composable
internal fun SchemeTuning(
    initial: SchemeDraft,
    onCancel: () -> Unit,
    onConfirm: (SchemeDraft) -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf(initial) }
    var hex by rememberSaveable { mutableStateOf<String?>(null) }
    val palette = draft.palette()
    val base = palette.first()[BASE_SHADE]
    val valid = hex?.let { Rgb.parseHex(it) != null } ?: true
    fun adjust(updated: SchemeDraft) {
        draft = updated
        hex = null
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.scheme_tune)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(10.dp))) {
                    for (row in palette) {
                        for (color in row) {
                            Box(Modifier.weight(1f).fillMaxHeight().background(Color(color.toArgbInt())))
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                HexField(
                    value = hex ?: base.toHex(),
                    onValueChange = { input ->
                        val value = input.trim()
                        if (value.length <= 7) {
                            hex = value
                            Rgb.parseHex(value)?.let { draft = draft.withBase(it) }
                        }
                    },
                    isError = !valid,
                )
                TuneSlider(stringResource(R.string.scheme_hue), draft.hue.roundToInt().mod(360), 0..359, "°") {
                    adjust(draft.copy(hue = it.toDouble()))
                }
                val max = draft.harmony.maxAngle
                if (max > 0) {
                    TuneSlider(stringResource(R.string.scheme_angle), draft.angle, 5..max, "°") {
                        adjust(draft.copy(angle = it))
                    }
                }
                TuneSlider(stringResource(R.string.scheme_saturation), (draft.saturation * 100).roundToInt()) {
                    adjust(draft.copy(saturation = it / 100.0))
                }
                TuneSlider(stringResource(R.string.scheme_brightness), (draft.brightness * 100).roundToInt()) {
                    adjust(draft.copy(brightness = it / 100.0))
                }
                TuneSlider(stringResource(R.string.scheme_contrast), (draft.contrast * 100).roundToInt(), 10..100) {
                    adjust(draft.copy(contrast = it / 100.0))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(draft) }, enabled = valid) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun TuneSlider(
    label: String,
    value: Int,
    range: IntRange = 0..100,
    unit: String = "%",
    onChange: (Int) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f))
        Text("$value$unit")
    }
    Slider(
        value = value.toFloat(),
        onValueChange = { onChange(it.roundToInt()) },
        valueRange = range.first.toFloat()..range.last.toFloat(),
        modifier = Modifier.semantics { contentDescription = label },
    )
}
