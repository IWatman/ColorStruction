package com.colorstruction.data

import kotlinx.coroutines.CancellationException

/** The outcome of decoding and storing an imported palette. */
sealed interface PaletteImportResult {
    data class Success(val id: Long, val name: String, val paintCount: Int) : PaletteImportResult
    data class Failure(val reason: PaletteFileException.Reason) : PaletteImportResult
}

/**
 * Moves one palette in and out of the app as a [PaletteFileData] snapshot.
 *
 * Exports read the palette through [PaintRepository]; imports always create a new palette and
 * never touch existing ones.
 */
class PaletteTransfer(private val repository: PaintRepository) {

    /** Reads palette [paletteId] together with its paints in display order. */
    suspend fun export(paletteId: Long): PaletteFileData {
        val palette = repository.getPalettes().firstOrNull { it.id == paletteId }
            ?: throw IllegalArgumentException("No palette with id $paletteId")
        return PaletteFileData(
            name = palette.name,
            type = palette.type,
            paints = repository.getPaints(paletteId).map { paint ->
                PaintFileData(
                    name = paint.name,
                    color = paint.color,
                    tintingStrength = paint.tintingStrength,
                    note = paint.note,
                )
            },
        )
    }

    /** Decodes [text] before writing anything; a failed write leaves no partial palette. */
    suspend fun import(text: String): PaletteImportResult {
        val data = try {
            PaletteFileCodec.decode(text)
        } catch (e: PaletteFileException) {
            return PaletteImportResult.Failure(e.reason)
        }
        return try {
            val palette = repository.importPalette(data)
            PaletteImportResult.Success(palette.id, palette.name, data.paints.size)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            PaletteImportResult.Failure(PaletteFileException.Reason.STORAGE)
        }
    }
}

/** Keeps [desired] as-is unless it collides; a numbered variant still fits the file format. */
internal fun uniqueImportedPaletteName(desired: String, existing: List<String>): String {
    val taken = existing.mapTo(mutableSetOf()) { it.trim().lowercase() }
    val base = desired.trim()
    if (base.lowercase() !in taken) return desired

    var counter = 2
    while (true) {
        val suffix = " ($counter)"
        val prefix = base.take(PaletteFileCodec.MAX_NAME_LENGTH - suffix.length)
        // Taking UTF-16 units can cut a surrogate pair between its two halves.
        val safePrefix = if (prefix.lastOrNull()?.isHighSurrogate() == true) prefix.dropLast(1) else prefix
        val candidate = safePrefix.trimEnd() + suffix
        if (candidate.lowercase() !in taken) return candidate
        counter++
    }
}
