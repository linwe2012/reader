package com.linleon.reader.feature.library

import android.content.Context
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.linleon.reader.model.BookCoverBinding
import com.linleon.reader.model.BookCoverFontStyle
import com.linleon.reader.model.BookCoverFrame
import com.linleon.reader.model.BookCoverMotif
import com.linleon.reader.model.BookCoverMotifPosition
import com.linleon.reader.model.BookCoverMotifSize
import com.linleon.reader.model.BookCoverMotifTint
import com.linleon.reader.model.BookCoverPattern
import com.linleon.reader.model.BookCoverPatternIntensity
import com.linleon.reader.model.BookCoverPatternPlacement
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.BookCoverTextLayout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BookCoverCacheAndRendererTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        GeneratedCoverCache.clearAll(context)
    }

    @After
    fun tearDown() {
        GeneratedCoverCache.clearAll(context)
    }

    @Test
    fun cacheKeyChangesWhenAnyCoverPropertyChanges() {
        val base = sampleRequest(BookCoverStyle())
        val baseKey = GeneratedCoverCache.computeKey(base)
        assertNotEquals(baseKey, GeneratedCoverCache.computeKey(base.copy(title = "Other")))
        assertNotEquals(baseKey, GeneratedCoverCache.computeKey(base.copy(bgColorArgb = Color.DKGRAY)))
        assertNotEquals(
            baseKey,
            GeneratedCoverCache.computeKey(sampleRequest(BookCoverStyle(pattern = BookCoverPattern.SEIGAIHA))),
        )
        assertNotEquals(
            baseKey,
            GeneratedCoverCache.computeKey(sampleRequest(BookCoverStyle(motif = BookCoverMotif.FLORAL))),
        )
        assertNotEquals(
            baseKey,
            GeneratedCoverCache.computeKey(sampleRequest(BookCoverStyle(showRibbon = true))),
        )
    }

    @Test
    fun memoryAndDiskCacheHitAndSurviveMemoryClear() {
        val req = sampleRequest(BookCoverStyle(frame = BookCoverFrame.ORNATE, motif = BookCoverMotif.COMPASS))
        val key = GeneratedCoverCache.computeKey(req)
        assertNull(GeneratedCoverCache.getMemory(key))
        assertNull(GeneratedCoverCache.getDisk(context, key))

        val bmp = BookCoverRenderer.render(req, { null })
        val stored = GeneratedCoverCache.put(context, key, bmp, persistToDisk = true)
        assertSame(stored, GeneratedCoverCache.getMemory(key))
        assertEquals(1, GeneratedCoverCache.diskFileCount(context))

        GeneratedCoverCache.clearMemory()
        assertNull(GeneratedCoverCache.getMemory(key))

        val restored = GeneratedCoverCache.getDisk(context, key)
        assertNotNull(restored)
        assertEquals(req.widthPx, restored?.width)
        assertEquals(req.heightPx, restored?.height)
        assertNotNull(GeneratedCoverCache.getMemory(key))
    }

    @Test
    fun diskCacheEvictsOldestEntriesPastLimit() {
        val req = sampleRequest(BookCoverStyle())
        val total = GeneratedCoverCache.MAX_DISK_FILES + 5
        for (i in 0 until total) {
            val bmp = BookCoverRenderer.render(req.copy(title = "Book $i"), { null })
            GeneratedCoverCache.put(context, "key_$i", bmp, persistToDisk = true)
        }
        assertEquals(GeneratedCoverCache.MAX_DISK_FILES, GeneratedCoverCache.diskFileCount(context))
    }

    @Test
    fun rendererProducesNonBlankBitmapsForEveryOption() {
        BookCoverBinding.entries.forEach { binding ->
            val bmp = BookCoverRenderer.render(sampleRequest(BookCoverStyle(binding = binding)), { null })
            assertTrue(bmp.width > 0 && bmp.height > 0)
        }
        BookCoverFrame.entries.forEach { frame ->
            val bmp = BookCoverRenderer.render(sampleRequest(BookCoverStyle(frame = frame)), { null })
            assertTrue(bmp.width > 0 && bmp.height > 0)
        }
        BookCoverPattern.entries.forEach { pattern ->
            BookCoverPatternPlacement.entries.forEach { placement ->
                val bmp =
                    BookCoverRenderer.render(
                        sampleRequest(
                            BookCoverStyle(
                                pattern = pattern,
                                patternIntensity = BookCoverPatternIntensity.BOLD,
                                patternPlacement = placement,
                            ),
                        ),
                        { null },
                    )
                assertTrue(bmp.width > 0 && bmp.height > 0)
            }
        }
        BookCoverMotif.entries.forEach { motif ->
            val bmp =
                BookCoverRenderer.render(
                    sampleRequest(
                        BookCoverStyle(
                            motif = motif,
                            motifPosition = BookCoverMotifPosition.CENTER,
                            motifSize = BookCoverMotifSize.LARGE,
                            motifTint = BookCoverMotifTint.DUOTONE,
                        ),
                    ),
                    { null },
                )
            assertTrue(bmp.width > 0 && bmp.height > 0)
        }
        BookCoverTextLayout.entries.forEach { layout ->
            val title = if (layout == BookCoverTextLayout.VERTICAL_SLIP) "道德经" else "The Kingdom"
            val author = if (layout == BookCoverTextLayout.VERTICAL_SLIP) "老子" else "Olivia Wilson"
            val bmp =
                BookCoverRenderer.render(
                    sampleRequest(
                        BookCoverStyle(
                            textLayout = layout,
                            fontStyle = BookCoverFontStyle.SERIF,
                            motif = BookCoverMotif.FLORAL,
                            showRibbon = true,
                        ),
                    ).copy(title = title, author = author),
                    { null },
                )
            assertTrue(bmp.width > 0 && bmp.height > 0)
        }
    }

    @Test
    fun pbrBundleDistinguishesMetallicGoldFoilFromMatteCoverAndFlattensObiBand() {
        val ornate =
            sampleRequest(
                BookCoverStyle(
                    frame = BookCoverFrame.ORNATE,
                    motif = BookCoverMotif.FLORAL,
                    motifTint = BookCoverMotifTint.GOLD,
                    textLayout = BookCoverTextLayout.CENTERED,
                    goldFoilEnabled = true,
                    spotUvTitle = true,
                ),
            )
        val bundle = BookCoverPbrRenderer.renderBundle(ornate, tile = null)
        assertEquals(ornate.widthPx, bundle.albedo.width)
        assertEquals(ornate.widthPx, bundle.normal.width)
        assertEquals(ornate.widthPx, bundle.orm.width)
        assertEquals(ornate.widthPx, bundle.coat.width)
        assertEquals(ornate.widthPx, bundle.preview.width)

        var sawMetallic = false
        var sawDielectricMatte = false
        var sawGlossyClearcoat = false
        var maxMetal = 0
        var minRoughOnMetal = 255
        for (y in 0 until bundle.orm.height) {
            for (x in 0 until bundle.orm.width) {
                val px = bundle.orm.getPixel(x, y)
                val coatPx = bundle.coat.getPixel(x, y)
                assertEquals(255, Color.alpha(px))
                assertEquals(255, Color.alpha(coatPx))
                val ao = Color.red(px)
                val rough = Color.green(px)
                val metal = Color.blue(px)
                val clearcoat = Color.red(coatPx)
                assertTrue("AO channel must remain nonzero", ao > 0)
                if (metal > maxMetal) {
                    maxMetal = metal
                    minRoughOnMetal = rough
                }
                if (metal > 180 && rough < 80) sawMetallic = true
                if (metal < 10 && rough > 180) sawDielectricMatte = true
                if (clearcoat > 100) sawGlossyClearcoat = true
            }
        }
        assertTrue(
            "Expected metallic glossy gold foil pixels (maxMetal=$maxMetal, rough=$minRoughOnMetal)",
            sawMetallic,
        )
        assertTrue("Expected dielectric matte cloth pixels", sawDielectricMatte)
        assertTrue("Expected clearcoat packed into normal.B for foil/spot-UV", sawGlossyClearcoat)

        // Obi band (bottom 32%) resets to matte paper with zero metallic and zero clearcoat in normal.B.
        val obiReq =
            sampleRequest(
                BookCoverStyle(
                    textLayout = BookCoverTextLayout.OBI,
                    frame = BookCoverFrame.GLASS,
                    materialAuto = true,
                ),
            )
        val obiBundle = BookCoverPbrRenderer.renderBundle(obiReq, tile = null)
        val bandX = obiReq.widthPx / 2
        val bandY = (obiReq.heightPx * 0.85f).toInt()
        val bandPx = obiBundle.orm.getPixel(bandX, bandY)
        val bandCoatPx = obiBundle.coat.getPixel(bandX, bandY)
        assertEquals(255, Color.alpha(bandPx))
        assertEquals(0, Color.blue(bandPx))
        assertTrue("Expected nonzero AO under Obi band", Color.red(bandPx) > 200)
        assertTrue("Expected matte paper roughness under Obi band", Color.green(bandPx) > 200)
        assertEquals(255, Color.alpha(bandCoatPx))
        assertEquals(0, Color.red(bandCoatPx))
    }

    @Test
    fun mattePatchRetainsNonzeroAoAndRoughnessAfterDiskReload() {
        val matteReq =
            sampleRequest(
                BookCoverStyle(
                    frame = BookCoverFrame.CLEAN,
                    goldFoilEnabled = false,
                    spotUvTitle = false,
                ),
            )
        val key = GeneratedCoverCache.computeKey(matteReq)
        val bitmaps = BookCoverPbrRenderer.renderBundle(matteReq, tile = null)
        GeneratedCoverCache.putPbr(context, key, bitmaps, persistToDisk = true)
        GeneratedCoverCache.clearMemory()

        val restored = GeneratedCoverCache.getPbrDisk(context, key)
        assertNotNull(restored)
        val orm = restored!!.orm
        val normal = restored.normal
        val coat = restored.coat
        val sampleX = (matteReq.widthPx * 0.45f).toInt()
        val sampleY = (matteReq.heightPx * 0.40f).toInt()
        val ormPx = orm.getPixel(sampleX, sampleY)
        val normPx = normal.getPixel(sampleX, sampleY)
        val coatPx = coat.getPixel(sampleX, sampleY)

        assertEquals(255, Color.alpha(ormPx))
        assertEquals(255, Color.alpha(normPx))
        assertEquals(255, Color.alpha(coatPx))
        assertTrue("Matte patch AO must survive PNG disk reload", Color.red(ormPx) > 128)
        assertTrue("Matte patch roughness must survive PNG disk reload", Color.green(ormPx) > 128)
        assertEquals("Matte patch clearcoat should be 0", 0, Color.red(coatPx))

        val nx = (Color.red(normPx) / 255f) * 2f - 1f
        val ny = (Color.green(normPx) / 255f) * 2f - 1f
        val nzSquared = (1f - (nx * nx + ny * ny)).coerceAtLeast(0f)
        assertTrue("Reconstructed normal Z must be positive", nzSquared > 0.25f)
    }

    @Test
    fun pbrSmoothstepMatchesEndpointsAndMidpoint() {
        assertEquals(0f, pbrSmoothstep(0f, 8f, 0f), 1e-5f)
        assertEquals(0.5f, pbrSmoothstep(0f, 8f, 4f), 1e-5f)
        assertEquals(1f, pbrSmoothstep(0f, 8f, 8f), 1e-5f)
        assertEquals(0f, pbrSmoothstep(0.86f, 0.98f, 0.80f), 1e-5f)
        assertEquals(1f, pbrSmoothstep(0.86f, 0.98f, 0.99f), 1e-5f)
    }

    @Test
    fun pbrDiskCachePersistsMapsAndEvictsOldest() {
        val req = sampleRequest(BookCoverStyle(frame = BookCoverFrame.ORNATE, goldFoilEnabled = true))
        val key = GeneratedCoverCache.computeKey(req)
        val bitmaps = BookCoverPbrRenderer.renderBundle(req, tile = null)
        var foilSample: Pair<Int, Int>? = null
        loop@ for (y in 0 until bitmaps.orm.height) {
            for (x in 0 until bitmaps.orm.width) {
                val pixel = bitmaps.orm.getPixel(x, y)
                if (Color.blue(pixel) > 180 && Color.green(pixel) < 80) {
                    foilSample = x to y
                    break@loop
                }
            }
        }
        assertNotNull("Expected a glossy metallic foil sample", foilSample)
        val (foilX, foilY) = requireNotNull(foilSample)
        val expectedFoilPixel = bitmaps.orm.getPixel(foilX, foilY)
        GeneratedCoverCache.putPbr(context, key, bitmaps, persistToDisk = true)
        assertEquals(1, GeneratedCoverCache.pbrDiskSetCount(context))

        GeneratedCoverCache.clearMemory()
        assertNull(GeneratedCoverCache.getPbrMemory(key))
        val restored = GeneratedCoverCache.getPbrDisk(context, key)
        assertNotNull(restored)
        assertEquals(req.widthPx, restored?.albedo?.width)
        assertEquals(req.widthPx, restored?.normal?.width)
        assertEquals(req.widthPx, restored?.orm?.width)
        assertEquals(req.widthPx, restored?.coat?.width)
        assertEquals(req.widthPx, restored?.preview?.width)
        assertEquals(expectedFoilPixel, restored?.orm?.getPixel(foilX, foilY))

        for (i in 0 until GeneratedCoverCache.MAX_PBR_DISK_SETS + 3) {
            val next = BookCoverPbrRenderer.renderBundle(req.copy(title = "PBR $i"), tile = null)
            GeneratedCoverCache.putPbr(context, "pbr_$i", next, persistToDisk = true)
        }
        assertEquals(GeneratedCoverCache.MAX_PBR_DISK_SETS, GeneratedCoverCache.pbrDiskSetCount(context))
    }

    private fun sampleRequest(style: BookCoverStyle): CoverRenderRequest =
        CoverRenderRequest(
            bookId = "b1",
            title = "Designing Calm",
            author = "A. Lin",
            formatLabel = "EPUB",
            bgColorArgb = 0xFF1E293B.toInt(),
            fgColorArgb = 0xFFF8FAFC.toInt(),
            style = style,
            compact = false,
            widthPx = 240,
            heightPx = 352,
            densityBucket = 2f,
        )
}
