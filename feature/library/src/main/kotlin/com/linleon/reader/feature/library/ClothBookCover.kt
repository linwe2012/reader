package com.linleon.reader.feature.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCoverMaterial
import com.linleon.reader.model.BookCoverStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** Immutable PBR source arrays shared by offscreen cover synthesis (tiled or full-cover non-tiled). */
internal class PbrMaterialTile(
    val width: Int,
    val height: Int,
    val tiled: Boolean,
    val nx: FloatArray,
    val ny: FloatArray,
    val roughness: FloatArray,
    val ao: FloatArray,
    val tone: FloatArray,
) {
    val size: Int get() = width

    /** Bilinearly samples `(nx, ny, roughness, ao, tone)` at normalized coordinates `(u, v)`. */
    fun sampleBilinear(
        u: Float,
        v: Float,
        out: FloatArray,
    ) {
        val fx: Float
        val fy: Float
        val x0: Int
        val y0: Int
        val x1: Int
        val y1: Int
        if (tiled) {
            val wu = u - floor(u)
            val wv = v - floor(v)
            val sx = wu * width
            val sy = wv * height
            x0 = floor(sx).toInt().coerceIn(0, width - 1)
            y0 = floor(sy).toInt().coerceIn(0, height - 1)
            x1 = (x0 + 1) % width
            y1 = (y0 + 1) % height
            fx = sx - x0
            fy = sy - y0
        } else {
            val cu = u.coerceIn(0f, 1f)
            val cv = v.coerceIn(0f, 1f)
            val sx = cu * (width - 1)
            val sy = cv * (height - 1)
            x0 = floor(sx).toInt().coerceIn(0, width - 1)
            y0 = floor(sy).toInt().coerceIn(0, height - 1)
            x1 = (x0 + 1).coerceAtMost(width - 1)
            y1 = (y0 + 1).coerceAtMost(height - 1)
            fx = sx - x0
            fy = sy - y0
        }
        val i00 = y0 * width + x0
        val i10 = y0 * width + x1
        val i01 = y1 * width + x0
        val i11 = y1 * width + x1
        val w00 = (1f - fx) * (1f - fy)
        val w10 = fx * (1f - fy)
        val w01 = (1f - fx) * fy
        val w11 = fx * fy
        out[0] = nx[i00] * w00 + nx[i10] * w10 + nx[i01] * w01 + nx[i11] * w11
        out[1] = ny[i00] * w00 + ny[i10] * w10 + ny[i01] * w01 + ny[i11] * w11
        out[2] = roughness[i00] * w00 + roughness[i10] * w10 + roughness[i01] * w01 + roughness[i11] * w11
        out[3] = ao[i00] * w00 + ao[i10] * w10 + ao[i01] * w01 + ao[i11] * w11
        out[4] = tone[i00] * w00 + tone[i10] * w10 + tone[i01] * w01 + tone[i11] * w11
    }
}

/**
 * Generates and caches color-independent tileable relief shaders AND full PBR source maps
 * (`normal`, `roughness`, `AO`, `tone`) for the three cover materials documented in
 * `docs/book-materials/README.md`:
 * - [BookCoverMaterial.BOOK_CLOTH]: Poly Haven CC0 `book_pattern` normal + roughness + high-pass relief + AO.
 * - [BookCoverMaterial.BINDERY_WEAVE]: procedural regular basketweave.
 * - [BookCoverMaterial.MATTE_BOARD]: procedural shallow matte paper grain.
 */
internal object CoverMaterialCache {
    internal const val TILE_PX = 256
    private const val ASSETS_DIR = "book-materials/book-pattern"
    private const val LEATHER_ASSETS_DIR = "book-materials/brown-leather"
    private const val LEATHER_CROP_X_NUM = 160
    private const val LEATHER_CROP_W_NUM = 696
    private const val LEATHER_SRC_DIM = 1024
    private const val LEATHER_GRAIN_STRENGTH = 1.35f
    private const val LIGHT_ANGLE_RAD = -32.0 * PI / 180.0
    private const val TILT_ANGLE_RAD = -12.0 * PI / 180.0

    // An even number of threads per tile keeps the alternating weave seamless.
    private const val WEAVE_PERIOD = TILE_PX / 76.0

    private class Tile(
        private val bitmap: Bitmap,
        private val denseScale: Float = 1.7f,
    ) {
        private fun scaled(scale: Float): BitmapShader =
            BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
                if (scale != 1f) {
                    setLocalMatrix(Matrix().apply { setScale(scale, scale) })
                }
            }

        // Each shader has its own immutable local matrix; the bitmap is shared.
        private val normal = scaled(1f)
        private val phone = scaled(1.3f)
        private val dense = scaled(denseScale)

        fun forDensity(density: Float): BitmapShader =
            when {
                density >= 2.5f -> dense
                density >= 1.5f -> phone
                else -> normal
            }

        fun freshForDensity(density: Float): BitmapShader =
            scaled(
                when {
                    density >= 2.5f -> denseScale
                    density >= 1.5f -> 1.3f
                    else -> 1f
                },
            )
    }

    @Volatile
    private var clothLight: Tile? = null

    @Volatile
    private var clothDark: Tile? = null

    @Volatile
    private var weaveLight: Tile? = null

    @Volatile
    private var weaveDark: Tile? = null

    @Volatile
    private var boardLight: Tile? = null

    @Volatile
    private var boardDark: Tile? = null

    @Volatile
    private var glossyLight: Tile? = null

    @Volatile
    private var glossyDark: Tile? = null

    @Volatile
    private var leatherLight: Tile? = null

    @Volatile
    private var leatherDark: Tile? = null

    @Volatile
    private var mulberryLight: Tile? = null

    @Volatile
    private var mulberryDark: Tile? = null

    @Volatile
    private var clothPbr: PbrMaterialTile? = null

    @Volatile
    private var weavePbr: PbrMaterialTile? = null

    @Volatile
    private var boardPbr: PbrMaterialTile? = null

    @Volatile
    private var glossyPbr: PbrMaterialTile? = null

    @Volatile
    private var leatherPbr: PbrMaterialTile? = null

    @Volatile
    private var mulberryPbr: PbrMaterialTile? = null

    private val loadMutex = Mutex()

    @Volatile
    var isReady: Boolean = false
        private set

    // Reading a cached tile never builds or decodes on the UI thread.
    fun cachedShader(
        material: BookCoverMaterial,
        isDarkBg: Boolean,
        density: Float,
    ): BitmapShader? = tileFor(material, isDarkBg)?.forDensity(density)

    /** Creates a dedicated [BitmapShader] instance sharing the cached immutable bitmap for offscreen threads. */
    fun freshShader(
        material: BookCoverMaterial,
        isDarkBg: Boolean,
        density: Float,
    ): BitmapShader? = tileFor(material, isDarkBg)?.freshForDensity(density)

    private fun tileFor(
        material: BookCoverMaterial,
        isDarkBg: Boolean,
    ): Tile? =
        when (material) {
            BookCoverMaterial.BOOK_CLOTH ->
                if (isDarkBg) clothDark ?: weaveDark else clothLight ?: weaveLight
            BookCoverMaterial.BINDERY_WEAVE -> if (isDarkBg) weaveDark else weaveLight
            BookCoverMaterial.MATTE_BOARD -> if (isDarkBg) boardDark else boardLight
            BookCoverMaterial.GLOSSY_JACKET -> if (isDarkBg) glossyDark ?: boardDark else glossyLight ?: boardLight
            BookCoverMaterial.BURNISHED_LEATHER ->
                if (isDarkBg) leatherDark ?: weaveDark else leatherLight ?: weaveLight
            BookCoverMaterial.MULBERRY_PAPER ->
                if (isDarkBg) mulberryDark ?: boardDark else mulberryLight ?: boardLight
        }

    /** Returns the cached tileable PBR channel arrays for [material] (safe off main thread after [ensureReady]). */
    fun pbrTile(material: BookCoverMaterial): PbrMaterialTile? =
        when (material) {
            BookCoverMaterial.BOOK_CLOTH -> clothPbr ?: weavePbr
            BookCoverMaterial.BINDERY_WEAVE -> weavePbr
            BookCoverMaterial.MATTE_BOARD -> boardPbr
            BookCoverMaterial.GLOSSY_JACKET -> glossyPbr ?: boardPbr
            BookCoverMaterial.BURNISHED_LEATHER -> leatherPbr ?: clothPbr
            BookCoverMaterial.MULBERRY_PAPER -> mulberryPbr ?: boardPbr
        }

    suspend fun ensureReady(context: Context) {
        if (isReady) return
        val appContext = context.applicationContext
        loadMutex.withLock {
            if (isReady) return
            // Load real CC0 asset maps first to avoid building procedural leather only to overwrite it.
            withContext(Dispatchers.Default) {
                val lightAndDark = withContext(Dispatchers.IO) { buildBookClothShaders(appContext) }
                if (lightAndDark != null) {
                    clothLight = lightAndDark.first
                    clothDark = lightAndDark.second
                }
                val leatherPair = withContext(Dispatchers.IO) { buildBrownLeatherShaders(appContext) }
                if (leatherPair != null) {
                    leatherLight = leatherPair.first
                    leatherDark = leatherPair.second
                } else {
                    proceduralShader(BookCoverMaterial.BURNISHED_LEATHER, false)
                    proceduralShader(BookCoverMaterial.BURNISHED_LEATHER, true)
                }
                proceduralShader(BookCoverMaterial.BINDERY_WEAVE, false)
                proceduralShader(BookCoverMaterial.BINDERY_WEAVE, true)
                proceduralShader(BookCoverMaterial.MATTE_BOARD, false)
                proceduralShader(BookCoverMaterial.MATTE_BOARD, true)
                proceduralShader(BookCoverMaterial.GLOSSY_JACKET, false)
                proceduralShader(BookCoverMaterial.GLOSSY_JACKET, true)
                proceduralShader(BookCoverMaterial.MULBERRY_PAPER, false)
                proceduralShader(BookCoverMaterial.MULBERRY_PAPER, true)
                isReady = true
            }
        }
    }

    private fun proceduralShader(
        material: BookCoverMaterial,
        isDarkBg: Boolean,
    ): Tile {
        val existing = getProceduralSlot(material, isDarkBg)
        if (existing != null) return existing
        synchronized(this) {
            val recheck = getProceduralSlot(material, isDarkBg)
            if (recheck != null) return recheck
            val shader = buildProceduralShader(material, isDarkBg)
            setProceduralSlot(material, isDarkBg, shader)
            return shader
        }
    }

    private fun getProceduralSlot(
        material: BookCoverMaterial,
        isDarkBg: Boolean,
    ): Tile? =
        when (material) {
            BookCoverMaterial.BOOK_CLOTH,
            BookCoverMaterial.BINDERY_WEAVE,
            -> if (isDarkBg) weaveDark else weaveLight
            BookCoverMaterial.MATTE_BOARD -> if (isDarkBg) boardDark else boardLight
            BookCoverMaterial.GLOSSY_JACKET -> if (isDarkBg) glossyDark else glossyLight
            BookCoverMaterial.BURNISHED_LEATHER -> if (isDarkBg) leatherDark else leatherLight
            BookCoverMaterial.MULBERRY_PAPER -> if (isDarkBg) mulberryDark else mulberryLight
        }

    private fun setProceduralSlot(
        material: BookCoverMaterial,
        isDarkBg: Boolean,
        tile: Tile,
    ) {
        when (material) {
            BookCoverMaterial.BOOK_CLOTH,
            BookCoverMaterial.BINDERY_WEAVE,
            -> if (isDarkBg) weaveDark = tile else weaveLight = tile
            BookCoverMaterial.MATTE_BOARD -> if (isDarkBg) boardDark = tile else boardLight = tile
            BookCoverMaterial.GLOSSY_JACKET -> if (isDarkBg) glossyDark = tile else glossyLight = tile
            BookCoverMaterial.BURNISHED_LEATHER -> if (isDarkBg) leatherDark = tile else leatherLight = tile
            BookCoverMaterial.MULBERRY_PAPER -> if (isDarkBg) mulberryDark = tile else mulberryLight = tile
        }
    }

    private fun buildProceduralShader(
        material: BookCoverMaterial,
        isDarkBg: Boolean,
    ): Tile {
        val pbr = ensureProceduralPbrTile(material)
        val bitmap = Bitmap.createBitmap(TILE_PX, TILE_PX, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(TILE_PX * TILE_PX)
        val isBoard = material == BookCoverMaterial.MATTE_BOARD || material == BookCoverMaterial.GLOSSY_JACKET
        val lx = (sin(LIGHT_ANGLE_RAD - TILT_ANGLE_RAD) * 0.85).toFloat()
        val ly = -0.34f
        val lz = (cos(LIGHT_ANGLE_RAD - TILT_ANGLE_RAD) * 0.85).toFloat()
        val hx = (sin(LIGHT_ANGLE_RAD * 0.5 - TILT_ANGLE_RAD) * 0.9).toFloat()
        val hz = (cos(LIGHT_ANGLE_RAD * 0.5 - TILT_ANGLE_RAD) * 0.9).toFloat()
        val specPow =
            when (material) {
                BookCoverMaterial.GLOSSY_JACKET -> 36.0
                BookCoverMaterial.BURNISHED_LEATHER -> 24.0
                BookCoverMaterial.MATTE_BOARD, BookCoverMaterial.MULBERRY_PAPER -> 12.0
                else -> 20.0
            }
        val diffScale =
            when (material) {
                BookCoverMaterial.GLOSSY_JACKET -> 12f
                BookCoverMaterial.MATTE_BOARD -> 24f
                BookCoverMaterial.MULBERRY_PAPER -> 36f
                BookCoverMaterial.BURNISHED_LEATHER -> 54f
                else -> 68f
            }
        val specScale = if (isBoard) 10f else 18f
        val alphaBoost = if (isDarkBg) 1.48f else 1.15f

        for (i in pixels.indices) {
            pixels[i] =
                shadeReliefPixel(
                    pbr.nx[i],
                    pbr.ny[i],
                    pbr.tone[i] * 80f,
                    lx,
                    ly,
                    lz,
                    hx,
                    hz,
                    specPow,
                    diffScale,
                    specScale,
                    alphaBoost,
                )
        }
        bitmap.setPixels(pixels, 0, TILE_PX, 0, 0, TILE_PX, TILE_PX)
        return Tile(bitmap)
    }

    private fun ensureProceduralPbrTile(material: BookCoverMaterial): PbrMaterialTile {
        val current =
            when (material) {
                BookCoverMaterial.BOOK_CLOTH,
                BookCoverMaterial.BINDERY_WEAVE,
                -> weavePbr
                BookCoverMaterial.MATTE_BOARD -> boardPbr
                BookCoverMaterial.GLOSSY_JACKET -> glossyPbr
                BookCoverMaterial.BURNISHED_LEATHER -> leatherPbr
                BookCoverMaterial.MULBERRY_PAPER -> mulberryPbr
            }
        if (current != null) return current
        val built = buildProceduralPbrTile(material)
        when (material) {
            BookCoverMaterial.BOOK_CLOTH,
            BookCoverMaterial.BINDERY_WEAVE,
            -> weavePbr = built
            BookCoverMaterial.MATTE_BOARD -> boardPbr = built
            BookCoverMaterial.GLOSSY_JACKET -> glossyPbr = built
            BookCoverMaterial.BURNISHED_LEATHER -> leatherPbr = built
            BookCoverMaterial.MULBERRY_PAPER -> mulberryPbr = built
        }
        return built
    }

    private fun buildProceduralPbrTile(material: BookCoverMaterial): PbrMaterialTile {
        val count = TILE_PX * TILE_PX
        val nxArr = FloatArray(count)
        val nyArr = FloatArray(count)
        val roughArr = FloatArray(count)
        val aoArr = FloatArray(count)
        val toneArr = FloatArray(count)
        var seed = (836 + material.ordinal * 31).toLong()

        fun nextFloat(): Float {
            seed = (seed * 1664525L + 1013904223L) and 0xFFFFFFFFL
            return seed.toFloat() / 4294967296f
        }

        val params = material.pbrParams
        for (y in 0 until TILE_PX) {
            for (x in 0 until TILE_PX) {
                val idx = y * TILE_PX + x
                val noise = nextFloat() - 0.5f
                when (material) {
                    BookCoverMaterial.GLOSSY_JACKET -> {
                        val ripple = sin(x * 2.0 * PI / 64.0) * sin(y * 2.0 * PI / 64.0)
                        nxArr[idx] = (ripple * 0.015).toFloat()
                        nyArr[idx] = (noise * 0.012f)
                        roughArr[idx] = (params.roughness + noise * 0.04f).coerceIn(0.14f, 0.32f)
                        aoArr[idx] = 0.99f
                        toneArr[idx] = noise * 0.008f
                    }
                    BookCoverMaterial.BURNISHED_LEATHER -> {
                        // Organic multi-octave fallback used only when CC0 brown_leather assets are unavailable.
                        val n1 = organicHash(x / 6, y / 6) - 0.5f
                        val n2 = organicHash(x / 3 + 17, y / 3 + 29) - 0.5f
                        val dx = organicHash(x / 4 + 1, y / 4) - organicHash(x / 4 - 1, y / 4)
                        val dy = organicHash(x / 4, y / 4 + 1) - organicHash(x / 4, y / 4 - 1)
                        val grain = n1 * 0.65f + n2 * 0.35f
                        nxArr[idx] = dx * 0.28f + noise * 0.08f
                        nyArr[idx] = dy * 0.28f + noise * 0.08f
                        roughArr[idx] = (params.roughness - grain * 0.10f + noise * 0.04f).coerceIn(0.32f, 0.68f)
                        aoArr[idx] = (0.88f + grain * 0.14f).coerceIn(0.68f, 1.0f)
                        toneArr[idx] = grain * 0.032f + noise * 0.014f
                    }
                    BookCoverMaterial.MULBERRY_PAPER -> {
                        val fx = x * 2.0 * PI / 24.0
                        val fy = y * 2.0 * PI / 14.0
                        val fiber = (sin(fx + sin(fy * 0.8) * 1.5) * 0.6 + sin(fy * 1.7 + fx * 0.4) * 0.4).toFloat()
                        nxArr[idx] = fiber * 0.16f + noise * 0.09f
                        nyArr[idx] = noise * 0.12f - fiber * 0.08f
                        roughArr[idx] = (params.roughness + noise * 0.06f - fiber * 0.03f).coerceIn(0.84f, 0.99f)
                        aoArr[idx] = (0.92f + fiber * 0.06f).coerceIn(0.76f, 1.0f)
                        toneArr[idx] = fiber * 0.038f + noise * 0.026f
                    }
                    BookCoverMaterial.MATTE_BOARD -> {
                        nxArr[idx] = (nextFloat() - 0.5f) * 0.06f
                        nyArr[idx] = (nextFloat() - 0.5f) * 0.06f
                        roughArr[idx] = (params.roughness + noise * 0.06f).coerceIn(0.84f, 0.98f)
                        aoArr[idx] = (0.97f + noise * 0.05f).coerceIn(0.90f, 1.0f)
                        toneArr[idx] = noise * 0.03f
                    }
                    else -> {
                        val a = x * 2.0 * PI / WEAVE_PERIOD
                        val b = y * 2.0 * PI / WEAVE_PERIOD
                        val cell = floor(x / WEAVE_PERIOD).toInt() + floor(y / WEAVE_PERIOD).toInt()
                        val over = if (cell % 2 == 1) 1f else -1f
                        val crest = ((sin(a) + sin(b)) * 0.5).toFloat()
                        nxArr[idx] = cos(a).toFloat() * (0.28f + 0.08f * over)
                        nyArr[idx] = cos(b).toFloat() * (0.28f - 0.08f * over)
                        roughArr[idx] = (params.roughness - crest * 0.08f).coerceIn(0.58f, 0.86f)
                        aoArr[idx] = (0.86f + crest * 0.14f).coerceIn(0.68f, 1.0f)
                        toneArr[idx] = crest * 0.035f + noise * 0.02f
                    }
                }
            }
        }
        return PbrMaterialTile(TILE_PX, TILE_PX, true, nxArr, nyArr, roughArr, aoArr, toneArr)
    }

    private fun organicHash(
        ix: Int,
        iy: Int,
    ): Float {
        var h = ix * 374761393 + iy * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0x7FFFFFFF).toFloat() / 2147483647f
    }

    private fun buildBookClothShaders(context: Context): Pair<Tile, Tile>? {
        val decoded = mutableListOf<Bitmap>()

        fun load(name: String): Bitmap? = decodeAssetTile(context, "$ASSETS_DIR/$name")?.also { decoded.add(it) }
        return try {
            val color1 = load("color-1.jpg") ?: return null
            val color2 = load("color-2.jpg") ?: return null
            val normal = load("normal-gl.jpg") ?: return null
            val occlusion = load("ambient-occlusion.jpg") ?: return null
            val roughnessBmp = load("roughness.jpg")
            val w = TILE_PX
            val h = TILE_PX
            val c1 = IntArray(w * h)
            val c2 = IntArray(w * h)
            val nm = IntArray(w * h)
            val ao = IntArray(w * h)
            val rg = roughnessBmp?.let { IntArray(w * h).also { arr -> it.getPixels(arr, 0, w, 0, 0, w, h) } }
            color1.getPixels(c1, 0, w, 0, 0, w, h)
            color2.getPixels(c2, 0, w, 0, 0, w, h)
            normal.getPixels(nm, 0, w, 0, 0, w, h)
            occlusion.getPixels(ao, 0, w, 0, 0, w, h)

            val pbrNx = FloatArray(w * h)
            val pbrNy = FloatArray(w * h)
            val pbrRough = FloatArray(w * h)
            val pbrAo = FloatArray(w * h)
            val pbrTone = FloatArray(w * h)
            val clothParams = BookCoverMaterial.BOOK_CLOTH.pbrParams
            val lightPixels = IntArray(w * h)
            val darkPixels = IntArray(w * h)
            val lx = (sin(LIGHT_ANGLE_RAD - TILT_ANGLE_RAD) * 0.85).toFloat()
            val ly = -0.34f
            val lz = (cos(LIGHT_ANGLE_RAD - TILT_ANGLE_RAD) * 0.85).toFloat()
            val hx = (sin(LIGHT_ANGLE_RAD * 0.5 - TILT_ANGLE_RAD) * 0.9).toFloat()
            val hz = (cos(LIGHT_ANGLE_RAD * 0.5 - TILT_ANGLE_RAD) * 0.9).toFloat()

            for (y in 0 until h) {
                val up = (y + h - 1) % h
                val down = (y + 1) % h
                for (x in 0 until w) {
                    val left = (x + w - 1) % w
                    val right = (x + 1) % w
                    val idx = y * w + x
                    val nPx = nm[idx]
                    val nr = (nPx shr 16) and 0xFF
                    val ng = (nPx shr 8) and 0xFF
                    val nx = (nr / 127.5f - 1f) * clothParams.normalStrength
                    val ny = (ng / 127.5f - 1f) * clothParams.normalStrength
                    val center = (luma(c1[idx]) + luma(c2[idx])) * 0.5f
                    val neighbors =
                        (luma(c1[y * w + left]) + luma(c1[y * w + right]) + luma(c1[up * w + x]) + luma(c1[down * w + x])) * 0.25f
                    val highPass = (center - neighbors).coerceIn(-0.16f, 0.16f)
                    val aoVal = luma(ao[idx]).coerceIn(0.35f, 1.0f)
                    val roughSample = rg?.let { luma(it[idx]) } ?: clothParams.roughness
                    pbrNx[idx] = nx
                    pbrNy[idx] = ny
                    pbrRough[idx] = (roughSample * 0.45f + clothParams.roughness * 0.55f).coerceIn(0.58f, 0.96f)
                    pbrAo[idx] = aoVal
                    pbrTone[idx] = highPass * 0.42f + (aoVal - 0.72f) * 0.08f
                    var tone = highPass * 193.2f
                    tone += (aoVal - 0.7f).coerceIn(-0.3f, 0.3f) * 3f
                    lightPixels[idx] = shadeReliefPixel(nx, ny, tone, lx, ly, lz, hx, hz, 20.0, 98.9f, 17.25f, 1.15f)
                    darkPixels[idx] = shadeReliefPixel(nx, ny, tone * 1.34f, lx, ly, lz, hx, hz, 20.0, 132.92f, 17.25f, 1.48f)
                }
            }
            clothPbr = PbrMaterialTile(w, h, true, pbrNx, pbrNy, pbrRough, pbrAo, pbrTone)
            val lightBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val darkBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            lightBmp.setPixels(lightPixels, 0, w, 0, 0, w, h)
            darkBmp.setPixels(darkPixels, 0, w, 0, 0, w, h)
            val lightShader = Tile(lightBmp)
            // Keep the fine fibers legible on dense displays without allocating
            // another bitmap or changing the cover's underlying color.
            val darkShader = Tile(darkBmp, denseScale = 1.85f)
            lightShader to darkShader
        } finally {
            decoded.forEach { it.recycle() }
        }
    }

    /**
     * Loads the bundled CC0 `brown_leather` maps (Rob Tuytel, Poly Haven), crops the non-tiled
     * `696×1024` portrait window starting at `(160, 0)` (scaled proportionally at `inSampleSize = 2`),
     * reads `nor_gl`, `Rough`, and `AO` linearly, and caches a non-tiled [PbrMaterialTile].
     */
    private fun buildBrownLeatherShaders(context: Context): Pair<Tile, Tile>? {
        val decoded = mutableListOf<Bitmap>()

        fun load(name: String): Bitmap? =
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                context.assets.open("$LEATHER_ASSETS_DIR/$name").use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }.getOrNull()?.also { decoded.add(it) }

        return try {
            val diffuse = load("Diffuse.jpg") ?: return null
            val normal = load("nor_gl.jpg") ?: return null
            val roughBmp = load("Rough.jpg") ?: return null
            val aoBmp = load("AO.jpg") ?: return null
            val srcW = diffuse.width
            val srcH = diffuse.height
            if (normal.width != srcW || normal.height != srcH) return null
            if (roughBmp.width != srcW || roughBmp.height != srcH) return null
            if (aoBmp.width != srcW || aoBmp.height != srcH) return null

            val cropX = ((srcW * LEATHER_CROP_X_NUM) / LEATHER_SRC_DIM).coerceIn(0, (srcW - 1).coerceAtLeast(0))
            val cropW = ((srcW * LEATHER_CROP_W_NUM) / LEATHER_SRC_DIM).coerceIn(1, srcW - cropX)
            val cropH = srcH
            val count = cropW * cropH

            val diffPx = IntArray(count)
            val normPx = IntArray(count)
            val roughPx = IntArray(count)
            val aoPx = IntArray(count)
            diffuse.getPixels(diffPx, 0, cropW, cropX, 0, cropW, cropH)
            normal.getPixels(normPx, 0, cropW, cropX, 0, cropW, cropH)
            roughBmp.getPixels(roughPx, 0, cropW, cropX, 0, cropW, cropH)
            aoBmp.getPixels(aoPx, 0, cropW, cropX, 0, cropW, cropH)

            val pbrNx = FloatArray(count)
            val pbrNy = FloatArray(count)
            val pbrRough = FloatArray(count)
            val pbrAo = FloatArray(count)
            val pbrTone = FloatArray(count)
            val leatherParams = BookCoverMaterial.BURNISHED_LEATHER.pbrParams

            val lumaArr = FloatArray(count)
            for (i in 0 until count) {
                lumaArr[i] = luma(diffPx[i])
            }

            val lightPixels = IntArray(count)
            val darkPixels = IntArray(count)
            val lx = -0.48f
            val ly = -0.60f
            val lz = 0.64f
            val hx = -0.26f
            val hz = 0.90f

            for (y in 0 until cropH) {
                val up = (y - 1).coerceAtLeast(0)
                val down = (y + 1).coerceAtMost(cropH - 1)
                for (x in 0 until cropW) {
                    val left = (x - 1).coerceAtLeast(0)
                    val right = (x + 1).coerceAtMost(cropW - 1)
                    val idx = y * cropW + x
                    val nPx = normPx[idx]
                    val rawNx = ((nPx shr 16) and 0xFF) / 127.5f - 1f
                    // OpenGL nor_gl has +Y up; flip Y for Android screen coordinates (+Y down).
                    val rawNy = -(((nPx shr 8) and 0xFF) / 127.5f - 1f)
                    val rawNz = ((nPx and 0xFF) / 127.5f - 1f).coerceAtLeast(0.18f)
                    val nx = (rawNx / rawNz) * leatherParams.normalStrength
                    val ny = (rawNy / rawNz) * leatherParams.normalStrength

                    val center = lumaArr[idx]
                    val neighbors =
                        (lumaArr[y * cropW + left] + lumaArr[y * cropW + right] + lumaArr[up * cropW + x] + lumaArr[down * cropW + x]) *
                            0.25f
                    val highPass = ((center - neighbors) * LEATHER_GRAIN_STRENGTH).coerceIn(-0.14f, 0.14f)
                    val aoLinear = ((aoPx[idx] shr 16) and 0xFF) / 255f
                    val roughLinear = ((roughPx[idx] shr 16) and 0xFF) / 255f

                    pbrNx[idx] = nx
                    pbrNy[idx] = ny
                    pbrRough[idx] = (roughLinear * 0.65f + leatherParams.roughness * 0.35f).coerceIn(0.32f, 0.78f)
                    pbrAo[idx] = aoLinear.coerceIn(0.35f, 1.0f)
                    pbrTone[idx] = highPass * 0.45f + (aoLinear - 0.78f) * 0.08f

                    val shadeTone = highPass * 140f + (aoLinear - 0.75f) * 8f
                    lightPixels[idx] = shadeReliefPixel(nx, ny, shadeTone, lx, ly, lz, hx, hz, 24.0, 58f, 16f, 1.15f)
                    darkPixels[idx] = shadeReliefPixel(nx, ny, shadeTone * 1.25f, lx, ly, lz, hx, hz, 24.0, 74f, 16f, 1.45f)
                }
            }

            leatherPbr = PbrMaterialTile(cropW, cropH, false, pbrNx, pbrNy, pbrRough, pbrAo, pbrTone)
            val lightBmp = Bitmap.createBitmap(cropW, cropH, Bitmap.Config.ARGB_8888)
            val darkBmp = Bitmap.createBitmap(cropW, cropH, Bitmap.Config.ARGB_8888)
            lightBmp.setPixels(lightPixels, 0, cropW, 0, 0, cropW, cropH)
            darkBmp.setPixels(darkPixels, 0, cropW, 0, 0, cropW, cropH)
            Tile(lightBmp) to Tile(darkBmp)
        } finally {
            decoded.forEach { it.recycle() }
        }
    }

    private fun decodeAssetTile(
        context: Context,
        assetPath: String,
    ): Bitmap? {
        val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
        val decoded =
            runCatching {
                context.assets.open(assetPath).use { stream -> BitmapFactory.decodeStream(stream, null, opts) }
            }.getOrNull() ?: return null
        if (decoded.width == TILE_PX && decoded.height == TILE_PX) return decoded
        val scaled = Bitmap.createScaledBitmap(decoded, TILE_PX, TILE_PX, true)
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    private fun luma(pixel: Int): Float {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return (r * 0.2126f + g * 0.7152f + b * 0.0722f) / 255f
    }

    @Suppress("LongParameterList")
    private fun shadeReliefPixel(
        nx: Float,
        ny: Float,
        tone: Float,
        lx: Float,
        ly: Float,
        lz: Float,
        hx: Float,
        hz: Float,
        specPow: Double,
        diffScale: Float,
        specScale: Float,
        alphaBoost: Float,
    ): Int {
        val z = 1f / sqrt(1f + nx * nx + ny * ny)
        val diffuse = (nx * lx + ny * ly + lz) * z
        val specInput = (nx * hx - ny * 0.13f + hz) * z
        val spec = if (specInput > 0f) fastPowInt(specInput, specPow.toInt()) else 0f
        val delta = tone + (diffuse - lz) * diffScale + spec * specScale
        val alpha = (kotlin.math.abs(delta) * 2.2f * alphaBoost).toInt().coerceIn(0, 70)
        val rgb = if (delta >= 0f) 0x00FFFDF8 else 0x00000000
        return (alpha shl 24) or rgb
    }

    private fun fastPowInt(
        base: Float,
        exp: Int,
    ): Float {
        var result = 1f
        var b = base
        var e = exp
        while (e > 0) {
            if ((e and 1) != 0) result *= b
            b *= b
            e = e ushr 1
        }
        return result
    }
}

/** Mini swatch preview rendering a book cover material in [color] inside `BookDetailScreen`. */
@Composable
internal fun MaterialSwatchPreview(
    material: BookCoverMaterial,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isDarkBg = color.luminance() < 0.45f
    val density = LocalDensity.current.density
    var ready by remember { mutableStateOf(CoverMaterialCache.isReady) }
    LaunchedEffect(context) {
        CoverMaterialCache.ensureReady(context)
        ready = true
    }
    val shader = remember(material, isDarkBg, ready, density) { CoverMaterialCache.cachedShader(material, isDarkBg, density) }
    val paint = remember(shader) { shader?.let { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = it } } }
    val opacity by animateFloatAsState(if (ready) 1f else 0f, tween(140), label = "Material preview")
    Canvas(modifier = modifier.background(color)) {
        drawIntoCanvas { canvas ->
            if (paint != null) {
                paint.alpha = (255 * opacity).toInt()
                canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
            }
        }
    }
}

/**
 * Refined, tactile, customizable cover backed by the two-tier [GeneratedCoverCache] (RAM + disk).
 * Preserves all three tactile material textures from `docs/book-materials/README.md`:
 * Book cloth (Poly Haven CC0), Bindery weave, and Matte board.
 */
@Composable
internal fun ClothboundGeneratedCover(
    book: Book,
    bgColor: Color,
    fgColor: Color,
    compact: Boolean,
    material: BookCoverMaterial = BookCoverMaterial.BOOK_CLOTH,
    coverStyle: BookCoverStyle = BookCoverStyle(material = material),
    persistToDisk: Boolean = true,
    targetWidthPx: Int? = null,
    targetHeightPx: Int? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val resolvedMaterial = if (coverStyle.materialAuto) coverStyle.resolveMaterial() else material
    val effectiveStyle = if (coverStyle.materialAuto) coverStyle else coverStyle.copy(material = resolvedMaterial)
    val formatText = if (book.format.name == "MARKDOWN") "MD" else book.format.name
    val lightConfig = LocalCoverLightConfig.current
    val (bucketW, bucketH) =
        remember(compact, targetWidthPx, targetHeightPx) {
            if (targetWidthPx != null && targetHeightPx != null && targetWidthPx > 0 && targetHeightPx > 0) {
                GeneratedCoverCache.sizeForTarget(targetWidthPx, targetHeightPx)
            } else {
                GeneratedCoverCache.bucketSize(compact)
            }
        }
    val dBucket = remember(density) { GeneratedCoverCache.densityBucket(density) }
    val request =
        remember(
            book.id.value,
            book.effectiveTitle,
            book.effectiveAuthor,
            formatText,
            bgColor,
            fgColor,
            effectiveStyle,
            compact,
            bucketW,
            bucketH,
            dBucket,
            lightConfig,
        ) {
            CoverRenderRequest(
                bookId = book.id.value,
                title = book.effectiveTitle,
                author = book.effectiveAuthor,
                formatLabel = formatText,
                bgColorArgb = bgColor.toArgb(),
                fgColorArgb = fgColor.toArgb(),
                style = effectiveStyle,
                compact = compact,
                widthPx = bucketW,
                heightPx = bucketH,
                densityBucket = dBucket,
                lightConfig = lightConfig,
            )
        }
    val cacheKey = remember(request) { GeneratedCoverCache.computeKey(request) }
    var image by remember(cacheKey) { mutableStateOf(GeneratedCoverCache.getMemory(cacheKey)) }
    if (image == null) {
        LaunchedEffect(cacheKey, context, persistToDisk) {
            val fromDisk = withContext(Dispatchers.IO) { GeneratedCoverCache.getDisk(context, cacheKey) }
            if (fromDisk != null) {
                if (isActive) {
                    image = fromDisk
                    GeneratedCoverCache.recordRecentKey(context, cacheKey)
                }
                return@LaunchedEffect
            }
            CoverMaterialCache.ensureReady(context)
            if (!isActive) return@LaunchedEffect
            val rendered =
                BookCoverPbrRenderer.renderSemaphore.withPermit {
                    withContext(Dispatchers.Default) {
                        val tile = CoverMaterialCache.pbrTile(resolvedMaterial)
                        BookCoverPbrRenderer.renderPreviewOnly(request, tile)
                    }
                }
            if (!isActive) {
                rendered.recycle()
                return@LaunchedEffect
            }
            val stored = GeneratedCoverCache.put(context, cacheKey, rendered, persistToDisk = false)
            image = stored
            if (persistToDisk) {
                withContext(Dispatchers.IO) {
                    GeneratedCoverCache.persistDisk(context, cacheKey, rendered)
                    GeneratedCoverCache.recordRecentKey(context, cacheKey)
                }
            }
        }
    }
    val isDarkBg = bgColor.luminance() < 0.45f
    val loaded = image
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(bgColor)
                .semantics { text = AnnotatedString(book.effectiveTitle) },
    ) {
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Medium,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            // Instant solid + cached material fallback prevents blank flash on cold cache miss.
            val fallbackShader =
                remember(resolvedMaterial, isDarkBg, density) {
                    CoverMaterialCache.cachedShader(resolvedMaterial, isDarkBg, density)
                }
            val fallbackPaint =
                remember(fallbackShader) {
                    fallbackShader?.let {
                        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = it }
                    }
                }
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawIntoCanvas { canvas ->
                    if (fallbackPaint != null) {
                        canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, fallbackPaint)
                    }
                }
            }
        }
    }
}
