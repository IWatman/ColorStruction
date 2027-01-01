package com.colorstruction.data

import android.util.JsonReader
import android.util.JsonToken
import com.colorstruction.color.Rgb
import com.colorstruction.mixing.PaletteType
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.StringReader

/** A whole palette as stored in a palette file: the palette plus its paints in display order. */
data class PaletteFileData(
    val name: String,
    val type: PaletteType,
    val paints: List<PaintFileData>,
)

/** One paint inside a palette file. */
data class PaintFileData(
    val name: String,
    val color: Rgb,
    val tintingStrength: Double = 1.0,
    val note: String? = null,
)

/** A palette transfer failure; [reason] says why. */
class PaletteFileException(val reason: Reason) : Exception("Palette transfer failed: $reason") {
    /** Why a palette transfer failed. */
    enum class Reason {
        /** Not JSON at all, or JSON without the palette marker. */
        NOT_A_PALETTE,
        /** Written by a newer app version. */
        UNSUPPORTED_VERSION,
        /** A field has an unusable value. */
        INVALID,
        /** More text or more paints than the app accepts. */
        TOO_LARGE,
        /** The file was valid, but the palette could not be saved in the app. */
        STORAGE,
    }
}

/** Reads and writes the pretty-printed JSON palette format. */
object PaletteFileCodec {
    /** Marker that identifies a palette file. */
    const val FORMAT: String = "colorstruction-palette"
    /** Format version written by this app. */
    const val VERSION: Int = 1

    const val MAX_TEXT_LENGTH: Int = 1_000_000
    const val MAX_UTF8_BYTES: Int = 1_100_000
    const val MAX_PAINTS: Int = 500
    const val MAX_NAME_LENGTH: Int = 100
    const val MAX_NOTE_LENGTH: Int = 500
    const val MIN_TINTING_STRENGTH: Double = 0.1
    const val MAX_TINTING_STRENGTH: Double = 10.0
    private const val INDENT = 2
    private const val MAX_JSON_DEPTH = 32

    /** Serializes [data] to pretty-printed JSON, rejecting snapshots that cannot be imported. */
    fun encode(data: PaletteFileData): String {
        if (data.paints.size > MAX_PAINTS) throw reject(PaletteFileException.Reason.TOO_LARGE)
        requiredName(data.name)
        val paints = JSONArray()
        data.paints.forEach { paint ->
            requiredName(paint.name)
            noteOrNull(paint.note)
            validStrength(paint.tintingStrength)
            if (paint.color.r !in 0.0..1.0 || paint.color.g !in 0.0..1.0 || paint.color.b !in 0.0..1.0) {
                throw reject(PaletteFileException.Reason.INVALID)
            }
            paints.put(
                JSONObject()
                    .put("name", paint.name)
                    .put("color", paint.color.toHex())
                    .put("tintingStrength", paint.tintingStrength)
                    .put("note", paint.note ?: JSONObject.NULL),
            )
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("name", data.name)
            .put("type", data.type.name)
            .put("paints", paints)
            .toString(INDENT)
            .also(::validateTextSize)
    }

    /**
     * Parses [text] strictly.
     *
     * Unknown extra fields are ignored and an unknown `type` falls back to [PaletteType.OPAQUE].
     * Names and notes are preserved as written, never silently truncated to fit the limits.
     */
    fun decode(text: String): PaletteFileData {
        validateTextSize(text)
        val root = try {
            validateJsonStructure(text)
            JSONObject(text)
        } catch (_: JSONException) {
            throw reject(PaletteFileException.Reason.NOT_A_PALETTE)
        } catch (_: IOException) {
            throw reject(PaletteFileException.Reason.NOT_A_PALETTE)
        } catch (_: IllegalStateException) {
            throw reject(PaletteFileException.Reason.NOT_A_PALETTE)
        }
        if (root.opt("format") != FORMAT) throw reject(PaletteFileException.Reason.NOT_A_PALETTE)
        val version = (root.opt("version") as? Number)?.toDouble()
            ?: throw reject(PaletteFileException.Reason.INVALID)
        if (!version.isFinite() || version % 1.0 != 0.0) throw reject(PaletteFileException.Reason.INVALID)
        if (version > VERSION) throw reject(PaletteFileException.Reason.UNSUPPORTED_VERSION)
        if (version < 1) throw reject(PaletteFileException.Reason.INVALID)

        val typeName = root.opt("type") as? String
        val paints = root.opt("paints") as? JSONArray
            ?: throw reject(PaletteFileException.Reason.INVALID)
        if (paints.length() > MAX_PAINTS) throw reject(PaletteFileException.Reason.TOO_LARGE)

        return PaletteFileData(
            name = requiredName(root.opt("name")),
            type = PaletteType.entries.firstOrNull { it.name.equals(typeName, ignoreCase = true) }
                ?: PaletteType.OPAQUE,
            paints = (0 until paints.length()).map { index ->
                val paint = paints.opt(index) as? JSONObject
                    ?: throw reject(PaletteFileException.Reason.INVALID)
                decodePaint(paint)
            },
        )
    }

    private fun decodePaint(json: JSONObject): PaintFileData = PaintFileData(
        name = requiredName(json.opt("name")),
        color = (json.opt("color") as? String)?.let(Rgb::parseHex)
            ?: throw reject(PaletteFileException.Reason.INVALID),
        tintingStrength = json.opt("tintingStrength")?.let(::validStrength) ?: 1.0,
        note = noteOrNull(json.opt("note")),
    )

    private fun requiredName(raw: Any?): String {
        val name = raw as? String ?: throw reject(PaletteFileException.Reason.INVALID)
        if (name.isBlank()) throw reject(PaletteFileException.Reason.INVALID)
        return validText(name, MAX_NAME_LENGTH)
    }

    private fun noteOrNull(raw: Any?): String? {
        if (raw == null || raw === JSONObject.NULL) return null
        val note = raw as? String ?: throw reject(PaletteFileException.Reason.INVALID)
        return validText(note, MAX_NOTE_LENGTH)
    }

    private fun validStrength(raw: Any): Double {
        val strength = (raw as? Number)?.toDouble() ?: throw reject(PaletteFileException.Reason.INVALID)
        if (strength !in MIN_TINTING_STRENGTH..MAX_TINTING_STRENGTH) {
            throw reject(PaletteFileException.Reason.INVALID)
        }
        return strength
    }

    private fun validText(text: String, maxLength: Int): String {
        if (text.length > maxLength) throw reject(PaletteFileException.Reason.TOO_LARGE)
        if (!Charsets.UTF_8.newEncoder().canEncode(text)) throw reject(PaletteFileException.Reason.INVALID)
        return text
    }

    private fun validateTextSize(text: String) {
        if (text.length > MAX_TEXT_LENGTH || text.toByteArray(Charsets.UTF_8).size > MAX_UTF8_BYTES) {
            throw reject(PaletteFileException.Reason.TOO_LARGE)
        }
    }

    /** Rejects non-JSON syntax and bounds nesting before the recursive JSONObject parser runs. */
    private fun validateJsonStructure(text: String) {
        JsonReader(StringReader(text)).use { reader ->
            var depth = 0
            while (true) {
                when (reader.peek()) {
                    JsonToken.BEGIN_OBJECT, JsonToken.BEGIN_ARRAY -> {
                        if (++depth > MAX_JSON_DEPTH) throw reject(PaletteFileException.Reason.TOO_LARGE)
                        if (reader.peek() == JsonToken.BEGIN_OBJECT) reader.beginObject() else reader.beginArray()
                    }
                    JsonToken.END_OBJECT -> {
                        reader.endObject()
                        depth--
                    }
                    JsonToken.END_ARRAY -> {
                        reader.endArray()
                        depth--
                    }
                    JsonToken.NAME -> reader.nextName()
                    JsonToken.END_DOCUMENT -> return
                    else -> reader.skipValue()
                }
            }
        }
    }

    private fun reject(reason: PaletteFileException.Reason) = PaletteFileException(reason)
}

/**
 * Builds a safe file name for the palette called [name]: letters, digits, spaces, `-` and `_`
 * are kept, everything else becomes `_`. A blank name yields `palette.colorstruction.json`.
 */
fun suggestedFileName(name: String): String {
    val sanitized = name
        .map { if (it.isLetterOrDigit() || it in " -_()") it else '_' }
        .joinToString("")
        .trim()
        .take(60)
        .trim()
    return if (sanitized.isEmpty()) "palette.colorstruction.json" else "$sanitized.colorstruction.json"
}
