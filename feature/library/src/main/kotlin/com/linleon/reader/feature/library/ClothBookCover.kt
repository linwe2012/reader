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
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCoverMaterial
import com.linleon.reader.model.BookCoverStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Generates and caches color-independent tileable relief shaders for the three cover materials
 * documented in `docs/book-materials/README.md`:
 * - [BookCoverMaterial.BOOK_CLOTH]: Poly Haven CC0 `book_pattern` normal + high-pass relief + AO.
 * - [BookCoverMaterial.BINDERY_WEAVE]: procedural regular 3.4 px basketweave.
 * - [BookCoverMaterial.MATTE_BOARD]: procedural shallow matte paper grain.
 */
internal object CoverMaterialCache {
    private const val TILE_PX = 256
    private const val ASSETS_DIR = "book-materials/book-pattern"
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
        }

    suspend fun ensureReady(context: Context) {
        if (isReady) return
        val appContext = context.applicationContext
        loadMutex.withLock {
            if (isReady) return
            // All covers share this initialization, including the two procedural
            // fallbacks. No bitmap generation or asset decoding runs during draw.
            withContext(Dispatchers.Default) {
                proceduralShader(BookCoverMaterial.BINDERY_WEAVE, false)
                proceduralShader(BookCoverMaterial.BINDERY_WEAVE, true)
                proceduralShader(BookCoverMaterial.MATTE_BOARD, false)
                proceduralShader(BookCoverMaterial.MATTE_BOARD, true)
                val lightAndDark = withContext(Dispatchers.IO) { buildBookClothShaders(appContext) }
                if (lightAndDark != null) {
                    clothLight = lightAndDark.first
                    clothDark = lightAndDark.second
                }
                isReady = true
            }
        }
    }

    private fun proceduralShader(
        material: BookCoverMaterial,
        isDarkBg: Boolean,
    ): Tile {
        val existing =
            when (material) {
                BookCoverMaterial.BOOK_CLOTH,
                BookCoverMaterial.BINDERY_WEAVE,
                -> if (isDarkBg) weaveDark else weaveLight
                BookCoverMaterial.MATTE_BOARD -> if (isDarkBg) boardDark else boardLight
            }
        if (existing != null) return existing
        synchronized(this) {
            val recheck =
                when (material) {
                    BookCoverMaterial.BOOK_CLOTH,
                    BookCoverMaterial.BINDERY_WEAVE,
                    -> if (isDarkBg) weaveDark else weaveLight
                    BookCoverMaterial.MATTE_BOARD -> if (isDarkBg) boardDark else boardLight
                }
            if (recheck != null) return recheck
            val shader = buildProceduralShader(material, isDarkBg)
            when (material) {
                BookCoverMaterial.BOOK_CLOTH,
                BookCoverMaterial.BINDERY_WEAVE,
                -> if (isDarkBg) weaveDark = shader else weaveLight = shader
                BookCoverMaterial.MATTE_BOARD -> if (isDarkBg) boardDark = shader else boardLight = shader
            }
            return shader
        }
    }

    private fun buildProceduralShader(
        material: BookCoverMaterial,
        isDarkBg: Boolean,
    ): Tile {
        val bitmap = Bitmap.createBitmap(TILE_PX, TILE_PX, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(TILE_PX * TILE_PX)
        val isBoard = material == BookCoverMaterial.MATTE_BOARD
        val seedInit = if (isBoard) 837 else 836
        var seed = seedInit.toLong()

        fun nextFloat(): Float {
            seed = (seed * 1664525L + 1013904223L) and 0xFFFFFFFFL
            return seed.toFloat() / 4294967296f
        }

        val lx = (sin(LIGHT_ANGLE_RAD - TILT_ANGLE_RAD) * 0.85).toFloat()
        val ly = -0.34f
        val lz = (cos(LIGHT_ANGLE_RAD - TILT_ANGLE_RAD) * 0.85).toFloat()
        val hx = (sin(LIGHT_ANGLE_RAD * 0.5 - TILT_ANGLE_RAD) * 0.9).toFloat()
        val hz = (cos(LIGHT_ANGLE_RAD * 0.5 - TILT_ANGLE_RAD) * 0.9).toFloat()
        val specPow = if (isBoard) 12.0 else 20.0
        val reliefGain = if (isBoard) 1.4f else 1.6f
        val diffScale = (if (isBoard) 17f else 43f) * reliefGain
        val specScale = (if (isBoard) 8f else 15f) * 1.15f
        val alphaBoost = if (isDarkBg) 1.48f else 1.15f

        for (y in 0 until TILE_PX) {
            for (x in 0 until TILE_PX) {
                val nx: Float
                val ny: Float
                val tone: Float
                if (isBoard) {
                    nx = (nextFloat() - 0.5f) * 0.045f
                    ny = (nextFloat() - 0.5f) * 0.045f
                    tone = (nextFloat() - 0.5f) * 2.8f
                } else {
                    val a = x * 2.0 * PI / WEAVE_PERIOD
                    val b = y * 2.0 * PI / WEAVE_PERIOD
                    val over = if ((floor(x / WEAVE_PERIOD).toInt() + floor(y / WEAVE_PERIOD).toInt()) % 2 == 1) 1f else -1f
                    nx = cos(a).toFloat() * (0.14f + 0.045f * over)
                    ny = cos(b).toFloat() * (0.14f - 0.045f * over)
                    tone = (sin(a) + sin(b)).toFloat() * 0.65f + (nextFloat() - 0.5f) * 0.9f
                }
                pixels[y * TILE_PX + x] =
                    shadeReliefPixel(nx, ny, tone * reliefGain, lx, ly, lz, hx, hz, specPow, diffScale, specScale, alphaBoost)
            }
        }
        bitmap.setPixels(pixels, 0, TILE_PX, 0, 0, TILE_PX, TILE_PX)
        return Tile(bitmap)
    }

    private fun buildBookClothShaders(context: Context): Pair<Tile, Tile>? {
        val decoded = mutableListOf<Bitmap>()

        fun load(name: String): Bitmap? = decodeAssetTile(context, "$ASSETS_DIR/$name")?.also { decoded.add(it) }
        return try {
            val color1 = load("color-1.jpg") ?: return null
            val color2 = load("color-2.jpg") ?: return null
            val normal = load("normal-gl.jpg") ?: return null
            val occlusion = load("ambient-occlusion.jpg") ?: return null
            val w = TILE_PX
            val h = TILE_PX
            val c1 = IntArray(w * h)
            val c2 = IntArray(w * h)
            val nm = IntArray(w * h)
            val ao = IntArray(w * h)
            color1.getPixels(c1, 0, w, 0, 0, w, h)
            color2.getPixels(c2, 0, w, 0, 0, w, h)
            normal.getPixels(nm, 0, w, 0, 0, w, h)
            occlusion.getPixels(ao, 0, w, 0, 0, w, h)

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
                    val nx = (nr / 127.5f - 1f) * 0.94f
                    val ny = (ng / 127.5f - 1f) * 0.94f
                    val center = (luma(c1[idx]) + luma(c2[idx])) * 0.5f
                    val neighbors =
                        (luma(c1[y * w + left]) + luma(c1[y * w + right]) + luma(c1[up * w + x]) + luma(c1[down * w + x])) * 0.25f
                    var tone = (center - neighbors).coerceIn(-0.16f, 0.16f) * 193.2f
                    tone += (luma(ao[idx]) - 0.7f).coerceIn(-0.3f, 0.3f) * 3f
                    lightPixels[idx] = shadeReliefPixel(nx, ny, tone, lx, ly, lz, hx, hz, 20.0, 98.9f, 17.25f, 1.15f)
                    darkPixels[idx] = shadeReliefPixel(nx, ny, tone * 1.34f, lx, ly, lz, hx, hz, 20.0, 132.92f, 17.25f, 1.48f)
                }
            }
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
        val spec = if (specInput > 0f) specInput.toDouble().pow(specPow).toFloat() else 0f
        val delta = tone + (diffuse - lz) * diffScale + spec * specScale
        val alpha = (kotlin.math.abs(delta) * 2.2f * alphaBoost).toInt().coerceIn(0, 70)
        val rgb = if (delta >= 0f) 0x00FFFDF8 else 0x00000000
        return (alpha shl 24) or rgb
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
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val effectiveStyle = if (coverStyle.material == material) coverStyle else coverStyle.copy(material = material)
    val formatText = if (book.format.name == "MARKDOWN") "MD" else book.format.name
    val (bucketW, bucketH) = remember(compact) { GeneratedCoverCache.bucketSize(compact) }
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
            )
        }
    val cacheKey = remember(request) { GeneratedCoverCache.computeKey(request) }
    var image by remember(cacheKey) { mutableStateOf(GeneratedCoverCache.getMemory(cacheKey)) }
    if (image == null) {
        LaunchedEffect(cacheKey, context, persistToDisk) {
            val fromDisk = withContext(Dispatchers.IO) { GeneratedCoverCache.getDisk(context, cacheKey) }
            if (fromDisk != null) {
                if (isActive) image = fromDisk
                return@LaunchedEffect
            }
            CoverMaterialCache.ensureReady(context)
            if (!isActive) return@LaunchedEffect
            val rendered =
                withContext(Dispatchers.Default) {
                    BookCoverRenderer.render(request) { isDarkBg ->
                        CoverMaterialCache.freshShader(effectiveStyle.material, isDarkBg, dBucket)
                    }
                }
            if (!isActive) {
                rendered.recycle()
                return@LaunchedEffect
            }
            val stored =
                withContext(Dispatchers.IO) {
                    GeneratedCoverCache.put(context, cacheKey, rendered, persistToDisk = persistToDisk)
                }
            image = stored
        }
    }
    val isDarkBg = bgColor.luminance() < 0.45f
    val loaded = image
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(bgColor),
    ) {
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = book.effectiveTitle,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Medium,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            // Instant solid + cached material fallback prevents blank flash on cold cache miss.
            val fallbackShader =
                remember(material, isDarkBg, density) {
                    CoverMaterialCache.cachedShader(material, isDarkBg, density)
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
