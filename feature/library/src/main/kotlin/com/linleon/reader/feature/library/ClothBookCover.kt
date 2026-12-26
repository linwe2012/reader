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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCoverMaterial
import kotlinx.coroutines.Dispatchers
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
private object CoverMaterialCache {
    private const val TILE_PX = 256
    private const val ASSETS_DIR = "book-materials/book-pattern"
    private const val LIGHT_ANGLE_RAD = -32.0 * PI / 180.0
    private const val TILT_ANGLE_RAD = -12.0 * PI / 180.0

    // An even number of threads per tile keeps the alternating weave seamless.
    private const val WEAVE_PERIOD = TILE_PX / 76.0

    private class Tile(
        private val bitmap: Bitmap,
        denseScale: Float = 1.7f,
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
    ): BitmapShader? {
        val tile =
            when (material) {
                BookCoverMaterial.BOOK_CLOTH ->
                    if (isDarkBg) clothDark ?: weaveDark else clothLight ?: weaveLight
                BookCoverMaterial.BINDERY_WEAVE -> if (isDarkBg) weaveDark else weaveLight
                BookCoverMaterial.MATTE_BOARD -> if (isDarkBg) boardDark else boardLight
            }
        return tile?.forDensity(density)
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
 * Refined, tactile hardcover for generated covers (or when a book forces generated cover rendering).
 * Supports Book cloth (Poly Haven CC0), Bindery weave, and Matte board materials from
 * `docs/book-materials/README.md`.
 */
@Composable
internal fun ClothboundGeneratedCover(
    book: Book,
    bgColor: Color,
    fgColor: Color,
    compact: Boolean,
    material: BookCoverMaterial = BookCoverMaterial.BOOK_CLOTH,
) {
    val context = LocalContext.current
    val isDarkBg = bgColor.luminance() < 0.45f
    val density = LocalDensity.current
    var ready by remember { mutableStateOf(CoverMaterialCache.isReady) }
    LaunchedEffect(context) {
        CoverMaterialCache.ensureReady(context)
        ready = true
    }
    val materialOpacity by animateFloatAsState(if (ready) 1f else 0f, tween(140), label = "Cover material")
    val scrim = MaterialTheme.colorScheme.scrim
    val surface = MaterialTheme.colorScheme.surface
    val bindingShadow = lerp(bgColor, scrim, if (isDarkBg) 0.42f else 0.26f)
    val grooveDark = lerp(bgColor, scrim, if (isDarkBg) 0.52f else 0.34f)
    val grooveLight = lerp(bgColor, if (isDarkBg) fgColor else surface, if (isDarkBg) 0.18f else 0.28f)
    val topBevelHighlight = lerp(bgColor, if (isDarkBg) fgColor else surface, if (isDarkBg) 0.16f else 0.32f)
    val bottomBevelShadow = lerp(bgColor, scrim, if (isDarkBg) 0.48f else 0.28f)
    val materialShader =
        remember(material, isDarkBg, ready, density.density) {
            CoverMaterialCache.cachedShader(material, isDarkBg, density.density)
        }
    val materialPaint =
        remember(materialShader) {
            materialShader?.let { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = it } }
        }
    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxSize()
                .background(bgColor),
    ) {
        val coverWidthDp = maxWidth.value.coerceAtLeast(36f)
        val spineFraction = if (compact) 0.14f else 0.105f
        val spineWidthDp = (coverWidthDp * spineFraction).coerceIn(if (compact) 5f else 10f, 34f).dp
        val shoulderDp = minOf(spineWidthDp, (coverWidthDp * 0.05f).dp)
        val isMini = compact && coverWidthDp < MONOGRAM_BLEND_START_DP
        val shoulderPx = with(density) { shoulderDp.toPx() }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            drawRect(
                brush =
                    Brush.linearGradient(
                        0f to topBevelHighlight.copy(alpha = if (isDarkBg) 0.18f else 0.22f),
                        0.48f to Color.Transparent,
                        1f to bottomBevelShadow.copy(alpha = if (isDarkBg) 0.28f else 0.16f),
                        start = Offset.Zero,
                        end = Offset(w, h),
                    ),
            )
            drawIntoCanvas { canvas ->
                if (materialPaint != null) {
                    materialPaint.alpha = (255 * materialOpacity).toInt()
                    canvas.nativeCanvas.drawRect(0f, 0f, w, h, materialPaint)
                }
            }

            // Pressed board bevel hairlines.
            val bevel = 1.dp.toPx()
            drawLine(
                color = topBevelHighlight.copy(alpha = 0.36f),
                start = Offset(0f, bevel * 0.5f),
                end = Offset(w, bevel * 0.5f),
                strokeWidth = bevel,
            )
            drawLine(
                color = bottomBevelShadow.copy(alpha = 0.38f),
                start = Offset(0f, h - bevel * 0.5f),
                end = Offset(w, h - bevel * 0.5f),
                strokeWidth = bevel,
            )
            drawLine(
                color = bottomBevelShadow.copy(alpha = 0.30f),
                start = Offset(w - bevel * 0.5f, 0f),
                end = Offset(w - bevel * 0.5f, h),
                strokeWidth = bevel,
            )

            // A shallow shoulder on the continuous cloth surface. The front
            // board is flat beyond this narrow turn-in.
            drawRect(
                brush =
                    Brush.horizontalGradient(
                        0f to bindingShadow.copy(alpha = 0.40f),
                        0.32f to grooveLight.copy(alpha = 0.24f),
                        0.74f to Color.Transparent,
                        1f to bindingShadow.copy(alpha = 0.20f),
                        startX = 0f,
                        endX = shoulderPx,
                    ),
                topLeft = Offset.Zero,
                size = Size(shoulderPx, h),
            )

            // A fine hinge with a gently lit edge.
            val grooveW = (if (isMini) 0.55.dp else 0.8.dp).toPx()
            drawRect(
                color = grooveDark.copy(alpha = 0.52f),
                topLeft = Offset(shoulderPx, 0f),
                size = Size(grooveW, h),
            )
            drawRect(
                color = grooveLight.copy(alpha = if (isDarkBg) 0.28f else 0.36f),
                topLeft = Offset(shoulderPx + grooveW, 0f),
                size = Size(grooveW * 0.65f, h),
            )
            val ridgeShadowStart = shoulderPx + grooveW * 1.65f
            val ridgeShadowW = (if (isMini) 1.5.dp else 3.dp).toPx()
            drawRect(
                brush =
                    Brush.horizontalGradient(
                        colors =
                            listOf(
                                grooveDark.copy(alpha = if (isDarkBg) 0.12f else 0.08f),
                                Color.Transparent,
                            ),
                        startX = ridgeShadowStart,
                        endX = ridgeShadowStart + ridgeShadowW,
                    ),
                topLeft = Offset(ridgeShadowStart, 0f),
                size = Size(ridgeShadowW, h),
            )
        }

        val formatText = if (book.format.name == "MARKDOWN") "MD" else book.format.name
        val padStart = shoulderDp + if (compact) 3.dp else 8.dp
        val padSide = if (compact) 4.dp else 12.dp
        val longestWord =
            book.effectiveTitle
                .trim()
                .split(WHITESPACE_REGEX)
                .maxOfOrNull { it.length } ?: 1
        val availableWidth = (coverWidthDp - padStart.value - padSide.value).coerceAtLeast(1f)
        val preferredTitleSize = (coverWidthDp * 0.105f).coerceIn(8f, 20f)
        val titleSize =
            if (compact) {
                minOf(preferredTitleSize, availableWidth / (longestWord.coerceAtLeast(1) * 0.68f)).coerceAtLeast(6f)
            } else {
                preferredTitleSize
            }
        val labelSize = (coverWidthDp * 0.065f).coerceIn(7f, 12f)
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(
                        start = padStart,
                        end = padSide,
                        top = if (compact) 5.dp else 14.dp,
                        bottom = if (compact) 5.dp else 12.dp,
                    ),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatText,
                color = fgColor.copy(alpha = 0.82f),
                style =
                    TextStyle(
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Medium,
                        fontSize = labelSize.sp,
                    ),
                maxLines = 1,
            )
            Box(
                modifier = if (compact) Modifier.weight(1f).fillMaxWidth().padding(vertical = 3.dp) else Modifier,
                contentAlignment = Alignment.CenterStart,
            ) {
                // Paint the same measured glyphs behind the ink, leaving a narrow
                // dark upper lip and light lower lip like a pressed impression.
                var titleLayout by remember(book.effectiveTitle, titleSize, compact) {
                    mutableStateOf<TextLayoutResult?>(null)
                }
                val insetInk = lerp(bgColor, Color.Black, 0.48f).copy(alpha = 0.68f)
                val bevelInk = lerp(fgColor, Color.White, 0.30f).copy(alpha = 0.30f)
                Text(
                    text = book.effectiveTitle,
                    color = fgColor,
                    modifier =
                        Modifier.drawWithContent {
                            titleLayout?.let { layout ->
                                val bevel = minOf(0.8.dp.toPx(), titleSize.sp.toPx() * 0.055f)
                                drawText(layout, color = insetInk, topLeft = Offset(0f, -bevel))
                                drawText(layout, color = bevelInk, topLeft = Offset(0f, bevel * 0.42f))
                            }
                            drawContent()
                        },
                    onTextLayout = { titleLayout = it },
                    style =
                        TextStyle(
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = titleSize.sp,
                            lineHeight = (titleSize * 1.18f).sp,
                        ),
                    maxLines = if (compact) 3 else 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!compact) {
                Text(
                    text = book.effectiveAuthor,
                    color = fgColor.copy(alpha = 0.82f),
                    style = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = labelSize.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private const val MONOGRAM_BLEND_START_DP = 72f
private val WHITESPACE_REGEX = Regex("\\s+")
