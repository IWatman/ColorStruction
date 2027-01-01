package com.colorstruction.data

import android.app.Application
import com.colorstruction.color.Rgb
import com.colorstruction.mixing.PaletteType
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** JVM tests for [PaletteFileCodec] and [suggestedFileName]. Needs Robolectric for `org.json`. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PaletteFileCodecTest {

    private val white = Rgb.parseHex("#F5F3EF")!!
    private val blue = Rgb.parseHex("#1234AB")!!

    private fun reasonOf(text: String): PaletteFileException.Reason {
        try {
            PaletteFileCodec.decode(text)
        } catch (e: PaletteFileException) {
            return e.reason
        }
        throw AssertionError("Expected a PaletteFileException")
    }

    private fun json(
        vararg paints: String,
        name: String = "Test",
        type: String = "OPAQUE",
        version: Int = 1,
    ): String =
        """{"format":"colorstruction-palette","version":$version,"name":"$name",""" +
            """"type":"$type","paints":[${paints.joinToString(",")}]}"""

    private fun paint(
        name: String = "Paint",
        color: String = "#FFFFFF",
        strength: String = "1.0",
        note: String = "null",
    ): String = """{"name":"$name","color":"$color","tintingStrength":$strength,"note":$note}"""

    @Test
    fun roundTripKeepsEveryField() {
        val data = PaletteFileData(
            name = " Basic Acrylic ",
            type = PaletteType.WATERCOLOR,
            paints = listOf(
                PaintFileData("Titanium White", white, 1.0, null),
                PaintFileData(" Ultramarine ", blue, 0.75, "  cool blue 🖌  "),
                PaintFileData("White", white, 10.0, " "),
                PaintFileData("Blue", blue, 0.1, ""),
            ),
        )

        val decoded = PaletteFileCodec.decode(PaletteFileCodec.encode(data))

        assertEquals(data, decoded)
        assertNull(decoded.paints.first().note)
    }

    @Test
    fun encodeIsPrettyPrintedAndMarked() {
        val text = PaletteFileCodec.encode(PaletteFileData("P", PaletteType.OPAQUE, emptyList()))

        assertTrue(text, text.contains("colorstruction-palette"))
        assertTrue(text, text.contains("\n  \"format\""))
        assertTrue(text, text.contains("\"version\": 1"))
    }

    @Test
    fun rejectsNotJsonAndOtherJson() {
        assertEquals(PaletteFileException.Reason.NOT_A_PALETTE, reasonOf("not json at all"))
        assertEquals(PaletteFileException.Reason.NOT_A_PALETTE, reasonOf("""{"hello":1}"""))
        assertEquals(PaletteFileException.Reason.NOT_A_PALETTE, reasonOf("""[{"format":"x"}]"""))
        assertEquals(PaletteFileException.Reason.NOT_A_PALETTE, reasonOf(json() + "junk"))
    }

    @Test
    fun rejectsNewerVersionAndBadFields() {
        assertEquals(
            PaletteFileException.Reason.UNSUPPORTED_VERSION,
            reasonOf(json(paint(), version = 2)),
        )
        assertEquals(PaletteFileException.Reason.INVALID, reasonOf(json(paint(color = "#12"))))
        assertEquals(PaletteFileException.Reason.INVALID, reasonOf(json(paint(), name = "   ")))
        assertEquals(PaletteFileException.Reason.INVALID, reasonOf(json(paint(name = ""))))
        assertEquals(
            PaletteFileException.Reason.INVALID,
            reasonOf("""{"format":"colorstruction-palette","version":1,"name":"A"}"""),
        )
    }

    @Test
    fun rejectsOversizedFiles() {
        val big = JSONArray()
        repeat(PaletteFileCodec.MAX_PAINTS + 1) { big.put(JSONObject(paint(name = "p$it"))) }
        val manyPaints = JSONObject()
            .put("format", PaletteFileCodec.FORMAT)
            .put("version", 1)
            .put("name", "Big")
            .put("paints", big)
            .toString()

        assertEquals(PaletteFileException.Reason.TOO_LARGE, reasonOf(manyPaints))
        assertEquals(
            PaletteFileException.Reason.TOO_LARGE,
            reasonOf("x".repeat(PaletteFileCodec.MAX_TEXT_LENGTH + 1)),
        )
        assertEquals(
            PaletteFileException.Reason.TOO_LARGE,
            reasonOf("字".repeat(PaletteFileCodec.MAX_UTF8_BYTES / 3 + 1)),
        )
        assertEquals(
            PaletteFileException.Reason.TOO_LARGE,
            reasonOf(json().dropLast(1) + ""","nested":""" + "[".repeat(40) + "0" + "]".repeat(40) + "}"),
        )
    }

    @Test
    fun missingStrengthDefaultsButInvalidValuesAreRejected() {
        val decoded = PaletteFileCodec.decode(
            json(
                """{"name":"missing","color":"#FFFFFF"}""",
                paint(name = "strong", strength = "6.5"),
            ),
        )

        assertEquals(listOf(1.0, 6.5), decoded.paints.map { it.tintingStrength })
        for (strength in listOf("50.0", "0.01", "\"abc\"", "null")) {
            assertEquals(PaletteFileException.Reason.INVALID, reasonOf(json(paint(strength = strength))))
        }
    }

    @Test
    fun unknownTypeBecomesOpaqueAndZeroPaintsAreAllowed() {
        val decoded = PaletteFileCodec.decode(json(type = "OIL"))

        assertEquals(PaletteType.OPAQUE, decoded.type)
        assertEquals("Test", decoded.name)
        assertTrue(decoded.paints.isEmpty())
    }

    @Test
    fun rejectsLongNamesAndNotesInsteadOfTruncatingThem() {
        val longName = "n".repeat(PaletteFileCodec.MAX_NAME_LENGTH + 1)
        val longNote = "m".repeat(PaletteFileCodec.MAX_NOTE_LENGTH + 1)
        assertEquals(PaletteFileException.Reason.TOO_LARGE, reasonOf(json(name = longName)))
        assertEquals(PaletteFileException.Reason.TOO_LARGE, reasonOf(json(paint(name = longName))))
        assertEquals(PaletteFileException.Reason.TOO_LARGE, reasonOf(json(paint(note = "\"$longNote\""))))

        val palette = PaletteFileData("P", PaletteType.OPAQUE, listOf(PaintFileData("paint", blue)))
        assertCannotEncode(palette.copy(name = longName), PaletteFileException.Reason.TOO_LARGE)
        assertCannotEncode(
            palette.copy(paints = listOf(PaintFileData("paint", blue, note = longNote))),
            PaletteFileException.Reason.TOO_LARGE,
        )
    }

    @Test
    fun exportEnforcesPaintCountAndSerializedSize() {
        val paint = PaintFileData("n", blue)
        val palette = PaletteFileData("P", PaletteType.OPAQUE, List(PaletteFileCodec.MAX_PAINTS) { paint })
        assertEquals(palette, PaletteFileCodec.decode(PaletteFileCodec.encode(palette)))
        assertCannotEncode(palette.copy(paints = palette.paints + paint), PaletteFileException.Reason.TOO_LARGE)

        // Every field fits individually; JSON escaping and UTF-8 bytes make the full file too big.
        val large = paint.copy(name = "字".repeat(100), note = "字".repeat(300) + "\u0001".repeat(200))
        assertCannotEncode(palette.copy(paints = palette.paints.map { large }), PaletteFileException.Reason.TOO_LARGE)
        val escaped = paint.copy(note = "\u0001".repeat(500))
        assertCannotEncode(palette.copy(paints = palette.paints.map { escaped }), PaletteFileException.Reason.TOO_LARGE)
    }

    @Test
    fun exportRejectsValuesThatCouldOnlyBeEncodedLossily() {
        val paint = PaintFileData("p", blue)
        val data = PaletteFileData("P", PaletteType.OPAQUE, listOf(paint))
        for (badPaint in listOf(paint.copy(note = "\uD800"), paint.copy(tintingStrength = Double.NaN))) {
            assertCannotEncode(data.copy(paints = listOf(badPaint)), PaletteFileException.Reason.INVALID)
        }
    }

    private fun assertCannotEncode(data: PaletteFileData, reason: PaletteFileException.Reason) {
        val error = assertThrows(PaletteFileException::class.java) { PaletteFileCodec.encode(data) }
        assertEquals(reason, error.reason)
    }

    @Test
    fun suggestedFileNameSanitizes() {
        assertEquals("Моя палитра.colorstruction.json", suggestedFileName("Моя палитра"))
        assertEquals("a_b_c.colorstruction.json", suggestedFileName("a/b:c"))
        assertEquals("Basic Acrylic (2).colorstruction.json", suggestedFileName("Basic Acrylic (2)"))
        assertEquals("my_palette-1.colorstruction.json", suggestedFileName("  my_palette-1  "))
        assertEquals("palette.colorstruction.json", suggestedFileName("   "))
        assertEquals("___.colorstruction.json", suggestedFileName("///"))
        assertEquals(60 + ".colorstruction.json".length, suggestedFileName("x".repeat(200)).length)
    }
}
