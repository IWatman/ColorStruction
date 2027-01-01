package com.colorstruction.update

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class HttpApkDownloaderTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `retry and stale cleanup wait for cancelled producer to release its partial file`() = runBlocking {
        val unblockRead = CountDownLatch(1)
        val producerBlocked = CompletableDeferred<Unit>()
        val retryStarted = CompletableDeferred<Unit>()
        val requests = AtomicInteger()
        val expected = "new data".encodeToByteArray()
        val original = "old data".encodeToByteArray().inputStream()
        val blockedInput = object : InputStream() {
            private var firstRead = true

            override fun read(): Int = error("the downloader reads into a buffer")

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (firstRead) {
                    firstRead = false
                    return original.read(buffer, offset, minOf(4, length))
                }
                producerBlocked.complete(Unit)
                check(unblockRead.await(10, TimeUnit.SECONDS))
                return original.read(buffer, offset, length)
            }
        }
        val downloader = HttpApkDownloader(temp.newFolder(), 10_000, 10_000) { url ->
            val input = if (requests.incrementAndGet() == 1) {
                blockedInput
            } else {
                retryStarted.complete(Unit)
                expected.inputStream()
            }
            response(url, input, expected.size.toLong())
        }
        try {
            withTimeout(15_000) {
                val tag = "v0.2.0"
                val asset = ReleaseAsset("app.apk", "https://example.com/app.apk", expected.size.toLong())
                val first = launch { downloader.download(asset, tag).collect {} }
                producerBlocked.await()
                first.cancel()
                val cleanup = launch { downloader.clearStale("0.1.0") }
                val retry = async { downloader.download(asset, tag).toList() }

                try {
                    assertNull(withTimeoutOrNull(300) { retryStarted.await() })
                    assertFalse(cleanup.isCompleted)
                } finally {
                    unblockRead.countDown()
                }

                val finished = retry.await().last() as ApkDownloadEvent.Finished
                first.join()
                cleanup.join()
                assertArrayEquals(expected, finished.file.readBytes())
                assertEquals(listOf(finished.file), finished.file.parentFile!!.listFiles()!!.toList())
            }
        } finally {
            unblockRead.countDown()
        }
    }

    private fun response(url: URL, input: InputStream, size: Long): HttpURLConnection =
        object : HttpURLConnection(url) {
            override fun getResponseCode() = HTTP_OK
            override fun getContentLengthLong() = size
            override fun getInputStream() = input
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy() = false
        }
}
