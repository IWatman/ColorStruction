package com.colorstruction.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorHarmonyTest {
    private val red = SchemeDraft.from(Rgb(1.0, 0.0, 0.0))

    @Test
    fun baseColorSurvivesConversionAndModeChanges() {
        for (hex in listOf("#FF2800", "#3D933E", "#101010", "#23ACFE", "#E533A0", "#000000", "#FFFFFF")) {
            val draft = SchemeDraft.from(requireNotNull(Rgb.parseHex(hex)))
            for (mode in Harmony.entries) {
                val scheme = draft.withHarmony(mode)
                assertEquals(hex, scheme.selectedColor().toHex())
                assertEquals(5, scheme.palette().first().map { it.toHex() }.distinct().size)
            }
        }
    }

    @Test
    fun artistWheelStaysContinuousAtRedAndKeepsTheBaseWhenAdjustingContrast() {
        assertEquals(0.0, wheelToHsv(-1e-15), 1e-8)
        assertEquals(wheelToHsv(350.0), wheelToHsv(-10.0), 1e-8)
        val draft = SchemeDraft.from(requireNotNull(Rgb.parseHex("#FF2800")))
        assertEquals(7.0, draft.hue, 0.5)
        val normal = draft.palette()
        val high = draft.copy(contrast = 1.0).palette()
        for (row in high.indices) {
            assertEquals(normal[row][BASE_SHADE], high[row][BASE_SHADE])
            assertEquals("#FFFFFF", high[row].first().toHex())
            assertEquals("#000000", high[row].last().toHex())
        }
    }

    @Test
    fun modesPlaceHandlesAroundTheBaseAndItsOpposite() {
        assertEquals(listOf(0.0), Harmony.MONO.offsets(30))
        assertEquals(listOf(0.0, 180.0), Harmony.COMPLEMENT.offsets(30))
        assertEquals(listOf(0.0, 120.0, 240.0), Harmony.TRIAD.offsets(60))
        assertEquals(listOf(0.0, 90.0, 180.0, 270.0), Harmony.TETRAD.offsets(90))
        assertEquals(listOf(0.0, -30.0, 30.0), Harmony.ANALOGOUS.offsets(30))
        assertEquals(listOf(0.0, -30.0, 30.0, 180.0), Harmony.ACCENTED.offsets(30))
    }

    @Test
    fun handleDragsAcrossRedRespectLimitsAndKeepTheSelectedShade() {
        val tetrad = red.copy(hue = 350.0, row = 3, shade = 4)
        assertEquals(25, tetrad.moveHandle(1, 15.0).angle)
        assertEquals(25, tetrad.moveHandle(3, 195.0).angle)
        assertEquals(90, tetrad.moveHandle(1, 100.0).angle)
        assertEquals(5, tetrad.moveHandle(1, 350.0).angle)
        val rotated = tetrad.moveHandle(2, 15.0)
        assertEquals(195.0, rotated.hue, 1e-8)
        assertEquals(rotated.palette()[3][4], rotated.selectedColor())
        val triad = tetrad.withHarmony(Harmony.TRIAD)
        assertEquals(45, triad.moveHandle(1, 125.0).angle)
        assertEquals(45, triad.moveHandle(2, 215.0).angle)
        assertEquals(0, triad.row)
        assertEquals(BASE_SHADE, triad.shade)
        assertTrue(triad.withHarmony(Harmony.MONO).palette().size == 1)
    }
}
