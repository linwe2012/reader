package com.linleon.reader.feature.library.importer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.linleon.reader.model.BookId
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CoverCacheSafetyTest {
    @After
    fun removeSyntheticCoverFiles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        File(context.filesDir, "covers")
            .listFiles()
            .orEmpty()
            .filter { it.name.startsWith("safety-cover-book-") || it.name.startsWith("safety-cover-concurrent-") }
            .forEach(File::delete)
    }

    @Test
    fun replacingCoverForSameBookDoesNotMutatePreviouslyPublishedBytes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val extractor = ReadiumMetadataExtractor(context)
        val save =
            ReadiumMetadataExtractor::class.java.declaredMethods
                .single { it.name.startsWith("saveCoverBytes") }
                .apply { isAccessible = true }
        val bookId = BookId("safety-cover-book")
        val firstBytes = byteArrayOf(0x11, 0x22, 0x33)
        val secondBytes = byteArrayOf(0x44, 0x55, 0x66)

        val firstPath = save.invoke(extractor, bookId.value, firstBytes, "image/jpeg") as String
        val secondPath = save.invoke(extractor, bookId.value, secondBytes, "image/jpeg") as String

        assertNotEquals("Each immutable cover version needs its own cache path", firstPath, secondPath)
        assertArrayEquals(firstBytes, File(firstPath).readBytes())
        assertArrayEquals(secondBytes, File(secondPath).readBytes())
    }

    @Test
    fun concurrentWritersAndReadersOnlySeeCompleteImmutableCoverBytes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val extractor = ReadiumMetadataExtractor(context)
        val save =
            ReadiumMetadataExtractor::class.java.declaredMethods
                .single { it.name.startsWith("saveCoverBytes") }
                .apply { isAccessible = true }
        val bookId = BookId("safety-cover-concurrent")
        val originalBytes = ByteArray(256_000) { index -> (index * 7).toByte() }
        val originalPath = save.invoke(extractor, bookId.value, originalBytes, "image/jpeg") as String
        val nextPayloads =
            (0 until 8).map { seed ->
                ByteArray(256_000) { index -> (index * (seed + 13)).toByte() }
            }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(9)

        try {
            val reader =
                pool.submit {
                    check(start.await(5, TimeUnit.SECONDS))
                    repeat(200) { assertArrayEquals(originalBytes, File(originalPath).readBytes()) }
                }
            val writers =
                nextPayloads.map { payload ->
                    pool.submit {
                        check(start.await(5, TimeUnit.SECONDS))
                        repeat(3) {
                            val path = save.invoke(extractor, bookId.value, payload, "image/jpeg") as String
                            assertArrayEquals(payload, File(path).readBytes())
                        }
                    }
                }
            start.countDown()
            writers.forEach { it.get(10, TimeUnit.SECONDS) }
            reader.get(10, TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
        }
    }
}
