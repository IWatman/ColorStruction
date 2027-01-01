package com.colorstruction.ui.paints

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.colorstruction.data.PaletteFileCodec
import com.colorstruction.ui.SharedFileUriFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PaletteTransferIoTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun sharingSameNameKeepsBothUrisAndTheirOriginalContents() {
        val name = "Same palette.colorstruction.json"
        // FileProvider cannot resolve Windows paths under Robolectric; the file URI keeps the
        // same contract for the share-sheet consumer.
        val factory = SharedFileUriFactory { _, file -> Uri.fromFile(file) }
        val first = requireNotNull(createSharedFileUri(context, name, """{"original":true}""", factory))
        val second = requireNotNull(createSharedFileUri(context, name, """{"changed":true}""", factory))

        assertNotEquals(first, second)
        assertEquals(name, File(requireNotNull(first.path)).name)
        assertEquals(name, File(requireNotNull(second.path)).name)
        assertEquals(PaletteReadResult.Text("""{"original":true}"""), readPaletteFile(context, first))
        assertEquals(PaletteReadResult.Text("""{"changed":true}"""), readPaletteFile(context, second))
    }

    @Test
    fun stagedSaveUsesSmallTokenAndCopiesExactSnapshotOnce() {
        val json = """{"name":"${"🖌".repeat(100_000)}"}"""
        val token = requireNotNull(stagePaletteExport(context, json))
        val target = File(context.cacheDir, "chosen.json")
        target.writeText(json + "old contents")
        val uri = Uri.fromFile(target)

        assertTrue(token.length < 100)
        assertTrue(finishPaletteExport(context, token, uri))
        assertEquals(json, target.readText())
        assertFalse(finishPaletteExport(context, token, uri))
    }

    @Test
    fun cancellingSaveDiscardsSnapshot() {
        val token = requireNotNull(stagePaletteExport(context, "{}"))
        val target = Uri.fromFile(File(context.cacheDir, "not-written.json"))

        assertTrue(finishPaletteExport(context, token, null))
        assertFalse(finishPaletteExport(context, token, target))
    }

    @Test
    fun readDistinguishesOversizedMissingAndInvalidUtf8Files() {
        val file = File(context.cacheDir, "import.json")
        val uri = Uri.fromFile(file)
        assertEquals(PaletteReadResult.Unreadable, readPaletteFile(context, uri))

        file.writeBytes(ByteArray(PaletteFileCodec.MAX_UTF8_BYTES + 1))
        assertEquals(PaletteReadResult.TooLarge, readPaletteFile(context, uri))

        file.writeBytes(byteArrayOf(0xC3.toByte(), 0x28))
        assertEquals(PaletteReadResult.Unreadable, readPaletteFile(context, uri))

        file.writeText("")
        assertEquals(PaletteReadResult.Text(""), readPaletteFile(context, uri))
    }
}
