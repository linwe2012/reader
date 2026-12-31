package com.linleon.reader.feature.library

import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.unit.dp
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCoverStyle
import com.linleon.reader.model.CoverLightConfig
import com.linleon.reader.model.ReaderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.roundToInt

/** App-wide 3D reading-lamp point light configuration for PBR book covers. */
val LocalCoverLightConfig = staticCompositionLocalOf { CoverLightConfig.DEFAULT }

@Volatile
private var pbrShaderWarmed = false

@Volatile
private var prewarmedPbrShader: Any? = null

/** Pre-compiles the cover AGSL RuntimeShader once off the UI thread so first open from Library stays smooth. */
fun prewarmPbrCoverShader() {
    if (pbrShaderWarmed || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    pbrShaderWarmed = true
    prewarmedPbrShader = runCatching { RuntimeShader(COVER_PBR_AGSL) }.getOrNull()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun acquirePbrCoverShader(): RuntimeShader? {
    val warmed = prewarmedPbrShader as? RuntimeShader
    if (warmed != null) {
        synchronized(COVER_PBR_AGSL) {
            val taken = prewarmedPbrShader as? RuntimeShader
            if (taken != null) {
                prewarmedPbrShader = null
                return taken
            }
        }
    }
    return runCatching { RuntimeShader(COVER_PBR_AGSL) }.getOrNull()
}

/**
 * Pre-warms a generated book cover's PBR map bundle in [GeneratedCoverCache] off the UI thread
 * so opening a book from Library hits RAM immediately on frame 0.
 */
suspend fun prewarmPbrCover(
    context: Context,
    book: Book,
    bgColor: Color,
    fgColor: Color,
    coverStyle: BookCoverStyle,
    density: Float,
    lightConfig: CoverLightConfig,
    highRes: Boolean = false,
) {
    val resolvedMaterial = coverStyle.resolveMaterial()
    val effectiveStyle =
        if (coverStyle.materialAuto) coverStyle else coverStyle.copy(material = resolvedMaterial)
    val formatText = if (book.format.name == "MARKDOWN") "MD" else book.format.name
    val (bucketW, bucketH) = GeneratedCoverCache.bucketSize(compact = false, highRes = highRes)
    val dBucket = GeneratedCoverCache.densityBucket(density)
    val request =
        CoverRenderRequest(
            bookId = book.id.value,
            title = book.effectiveTitle,
            author = book.effectiveAuthor,
            formatLabel = formatText,
            bgColorArgb = bgColor.toArgb(),
            fgColorArgb = fgColor.toArgb(),
            style = effectiveStyle,
            compact = false,
            widthPx = bucketW,
            heightPx = bucketH,
            densityBucket = dBucket,
            lightConfig = lightConfig.sanitized(),
        )
    val cacheKey = GeneratedCoverCache.computeKey(request)
    if (GeneratedCoverCache.getPbrMemory(cacheKey) != null) return
    val fromDisk = withContext(Dispatchers.IO) { GeneratedCoverCache.getPbrDisk(context, cacheKey) }
    if (fromDisk != null) return
    CoverMaterialCache.ensureReady(context)
    if (!currentCoroutineContext().isActive) return
    val rendered =
        BookCoverPbrRenderer.renderSemaphore.withPermit {
            withContext(Dispatchers.Default) {
                val tile = CoverMaterialCache.pbrTile(resolvedMaterial)
                BookCoverPbrRenderer.renderBundle(request, tile)
            }
        }
    if (!currentCoroutineContext().isActive) {
        rendered.albedo.recycle()
        rendered.normal.recycle()
        rendered.orm.recycle()
        rendered.preview.recycle()
        return
    }
    val stored = GeneratedCoverCache.putPbr(context, cacheKey, rendered, persistToDisk = false)
    withContext(Dispatchers.IO) {
        GeneratedCoverCache.persistPbrDisk(context, cacheKey, stored)
    }
}

/** Selects which PBR map channel is displayed on the live 3D cover mesh/preview. */
enum class PbrInspectChannel(
    val modeIndex: Int,
) {
    LIT(0),
    ALBEDO(1),
    ROUGHNESS(2),
    METALLIC(3),
    NORMAL(4),
    DEPTH(5),
}

/** Smooth Hermite interpolation between [edge0] and [edge1], clamped to `[0, 1]`. */
fun pbrSmoothstep(
    edge0: Float,
    edge1: Float,
    x: Float,
): Float {
    val span = edge1 - edge0
    if (span == 0f) return if (x < edge0) 0f else 1f
    val t = ((x - edge0) / span).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Real-time GPU Cook-Torrance microfacet PBR surface for customizable covers.
 * - Shares the exact cached rest-angle preview (`GeneratedCoverCache`) and cold-miss material
 *   fallback (`CoverMaterialCache`) with the shelf cover so zero-tilt and endpoint frames match.
 * - API 33+: draws the opaque resting preview as the base with aligned `ContentScale.Crop` UVs,
 *   then blends [COVER_PBR_AGSL] over it according to [liveWeightProvider] (skipping the live
 *   shader entirely at weight `0`). Numerical maps (`uNormal`, `uOrm`) are bound as raw buffers
 *   via `setInputBuffer`, while `uAlbedo` stays color-managed via `setInputShader`.
 * - API 26–32: displays the cached rest-angle pre-lit preview bitmap directly.
 */
@Composable
fun PbrBookCoverSurface(
    book: Book,
    bgColor: Color,
    fgColor: Color,
    coverStyle: BookCoverStyle,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    highRes: Boolean = false,
    progressBar: Float? = null,
    rotationYDegProvider: () -> Float = { 0f },
    tiltXDegProvider: () -> Float = { 0f },
    liveWeightProvider: () -> Float = { 1f },
    pivotX: Float = 0.5f,
    lightConfig: CoverLightConfig = LocalCoverLightConfig.current,
    liveLightOverride: CoverLightConfig? = null,
    liveLightConfigProvider: (() -> CoverLightConfig)? = null,
    inspectChannel: PbrInspectChannel = PbrInspectChannel.LIT,
    persistToDisk: Boolean = true,
    livePbrEnabled: Boolean = true,
    pomEnabled: Boolean = true,
    onPbrShaderActive: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val resolvedMaterial = coverStyle.resolveMaterial()
    val effectiveStyle =
        remember(coverStyle, resolvedMaterial) {
            if (coverStyle.materialAuto) coverStyle else coverStyle.copy(material = resolvedMaterial)
        }
    val formatText = if (book.format.name == "MARKDOWN") "MD" else book.format.name
    val effectiveCompact = compact && !highRes
    val (bucketW, bucketH) =
        remember(effectiveCompact, highRes) {
            GeneratedCoverCache.bucketSize(compact = effectiveCompact, highRes = highRes)
        }
    val dBucket = remember(density) { GeneratedCoverCache.densityBucket(density) }
    val sanitizedLight = remember(lightConfig) { lightConfig.sanitized() }
    val shaderLight = remember(liveLightOverride, sanitizedLight) { (liveLightOverride ?: sanitizedLight).sanitized() }
    val request =
        remember(
            book.id.value,
            book.effectiveTitle,
            book.effectiveAuthor,
            formatText,
            bgColor,
            fgColor,
            effectiveStyle,
            effectiveCompact,
            bucketW,
            bucketH,
            dBucket,
            sanitizedLight,
        ) {
            CoverRenderRequest(
                bookId = book.id.value,
                title = book.effectiveTitle,
                author = book.effectiveAuthor,
                formatLabel = formatText,
                bgColorArgb = bgColor.toArgb(),
                fgColorArgb = fgColor.toArgb(),
                style = effectiveStyle,
                compact = effectiveCompact,
                widthPx = bucketW,
                heightPx = bucketH,
                densityBucket = dBucket,
                lightConfig = sanitizedLight,
            )
        }
    val cacheKey = remember(request) { GeneratedCoverCache.computeKey(request) }
    // When rendering a high-res stage cover, seed frame 0 from the already-warm standard bundle
    // so there is zero blank flash while the higher-resolution PBR bundle loads or renders.
    val standardFallbackKey =
        remember(request, highRes) {
            if (!highRes) {
                null
            } else {
                val (stdW, stdH) = GeneratedCoverCache.bucketSize(compact = false, highRes = false)
                GeneratedCoverCache.computeKey(request.copy(compact = false, widthPx = stdW, heightPx = stdH))
            }
        }
    val exactMemoryBundle = remember(cacheKey) { GeneratedCoverCache.getPbrMemory(cacheKey) }
    val fallbackMemoryBundle = remember(standardFallbackKey) { standardFallbackKey?.let(GeneratedCoverCache::getPbrMemory) }
    val exactMemoryPreview = remember(cacheKey) { GeneratedCoverCache.getMemory(cacheKey) }
    val fallbackMemoryPreview = remember(standardFallbackKey) { standardFallbackKey?.let(GeneratedCoverCache::getMemory) }

    // Retain the previous cover for the same book while the new style renders so edits never flash blank.
    var displayedBundle by remember(book.id.value) { mutableStateOf(exactMemoryBundle ?: fallbackMemoryBundle) }
    var displayedPreview by remember(book.id.value) { mutableStateOf(exactMemoryPreview ?: fallbackMemoryPreview) }
    if (exactMemoryBundle != null && displayedBundle !== exactMemoryBundle) {
        displayedBundle = exactMemoryBundle
        displayedPreview = exactMemoryBundle.previewImage
    } else if (displayedBundle == null && fallbackMemoryBundle != null) {
        displayedBundle = fallbackMemoryBundle
    }
    if (exactMemoryPreview != null && displayedPreview !== exactMemoryPreview) {
        displayedPreview = exactMemoryPreview
    }

    if (exactMemoryBundle == null) {
        LaunchedEffect(cacheKey, context, persistToDisk) {
            if (displayedPreview == null) {
                val quickPreview =
                    withContext(Dispatchers.IO) {
                        GeneratedCoverCache.getPbrPreviewDisk(context, cacheKey)
                            ?: GeneratedCoverCache.getDisk(context, cacheKey)
                    }
                if (quickPreview != null && isActive) {
                    displayedPreview = quickPreview
                }
            }
            val fromDisk = withContext(Dispatchers.IO) { GeneratedCoverCache.getPbrDisk(context, cacheKey) }
            if (fromDisk != null) {
                if (isActive) {
                    displayedPreview = fromDisk.previewImage
                    displayedBundle = fromDisk
                    if (!highRes) GeneratedCoverCache.recordRecentKey(context, cacheKey)
                }
                return@LaunchedEffect
            }
            CoverMaterialCache.ensureReady(context)
            if (!isActive) return@LaunchedEffect
            val rendered =
                BookCoverPbrRenderer.renderSemaphore.withPermit {
                    withContext(Dispatchers.Default) {
                        val tile = CoverMaterialCache.pbrTile(resolvedMaterial)
                        BookCoverPbrRenderer.renderBundle(request, tile)
                    }
                }
            if (!isActive) {
                rendered.albedo.recycle()
                rendered.normal.recycle()
                rendered.orm.recycle()
                rendered.preview.recycle()
                return@LaunchedEffect
            }
            // Publish to RAM and update the UI immediately; debounce the 5-PNG disk write afterward.
            val stored = GeneratedCoverCache.putPbr(context, cacheKey, rendered, persistToDisk = false)
            displayedPreview = stored.previewImage
            displayedBundle = stored
            if (persistToDisk) {
                delay(80L)
                if (isActive) {
                    withContext(Dispatchers.IO) {
                        GeneratedCoverCache.persistPbrDisk(context, cacheKey, stored)
                        if (!highRes) GeneratedCoverCache.recordRecentKey(context, cacheKey)
                    }
                }
            }
        }
    }

    val bundle = exactMemoryBundle ?: displayedBundle
    val restPreview = exactMemoryPreview ?: displayedPreview

    val loaded = bundle
    val pbrReady = livePbrEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && loaded != null
    LaunchedEffect(pbrReady) { onPbrShaderActive(pbrReady) }
    val isDarkBg = bgColor.luminance() < 0.45f

    Box(
        modifier =
            modifier
                .background(bgColor)
                .semantics { text = AnnotatedString(book.effectiveTitle) },
    ) {
        if (livePbrEnabled && loaded != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            AgslPbrCanvas(
                bundle = loaded,
                sheen = resolvedMaterial.pbrParams.sheen,
                clearcoatRoughness = resolvedMaterial.pbrParams.clearcoatRoughness,
                rotationYDegProvider = rotationYDegProvider,
                tiltXDegProvider = tiltXDegProvider,
                liveWeightProvider = liveWeightProvider,
                pivotX = pivotX,
                lightConfig = shaderLight,
                liveLightConfigProvider = liveLightConfigProvider,
                inspectChannel = inspectChannel,
                pomEnabled = pomEnabled,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val activePreview = loaded?.previewImage ?: restPreview
            if (activePreview != null) {
                Image(
                    bitmap = activePreview,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.Medium,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                // Share the exact same cold-miss tactile fallback as ClothboundGeneratedCover.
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
        if (progressBar != null) {
            val fraction = progressBar.coerceIn(0f, 1f)
            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(if (compact) 3.dp else 4.dp)
                        .background(Color.Black.copy(alpha = 0.28f)),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun AgslPbrCanvas(
    bundle: CachedPbrBundle,
    sheen: Float,
    clearcoatRoughness: Float,
    rotationYDegProvider: () -> Float,
    tiltXDegProvider: () -> Float,
    liveWeightProvider: () -> Float,
    pivotX: Float,
    lightConfig: CoverLightConfig,
    liveLightConfigProvider: (() -> CoverLightConfig)?,
    inspectChannel: PbrInspectChannel,
    pomEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val shader = remember { acquirePbrCoverShader() }
    val bindingCache =
        remember {
            object {
                var bundle: CachedPbrBundle? = null
                var width: Float = -1f
                var height: Float = -1f
            }
        }
    val albedoShader =
        remember(bundle) {
            if (!bundle.preview.isRecycled) bundle.preview.setHasMipMap(true)
            if (!bundle.albedo.isRecycled) bundle.albedo.setHasMipMap(true)
            BitmapShader(bundle.albedo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
    val normalShader =
        remember(bundle) {
            BitmapShader(bundle.normal, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
    val ormShader =
        remember(bundle) {
            BitmapShader(bundle.orm, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
    val basePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val livePaint = remember(shader) { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val matrix = remember { Matrix() }

    if (shader == null) {
        Image(
            bitmap = bundle.previewImage,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.Medium,
            modifier = modifier,
        )
        return
    }

    Canvas(modifier = modifier) {
        val w = size.width.coerceAtLeast(1f)
        val h = size.height.coerceAtLeast(1f)
        val bw =
            bundle.preview.width
                .toFloat()
                .coerceAtLeast(1f)
        val bh =
            bundle.preview.height
                .toFloat()
                .coerceAtLeast(1f)
        // Match ContentScale.Crop center-crop mapping identically across rest preview and live maps.
        val scale = maxOf(w / bw, h / bh)
        val dx = (w - bw * scale) * 0.5f
        val dy = (h - bh * scale) * 0.5f
        matrix.reset()
        matrix.setScale(scale, scale)
        matrix.postTranslate(dx, dy)

        val effectiveWeight =
            if (inspectChannel != PbrInspectChannel.LIT) {
                1f
            } else {
                liveWeightProvider().coerceIn(0f, 1f)
            }

        // Skip drawing the resting preview underneath when the live shader is fully opaque (avoids 2x cover fillrate).
        if (effectiveWeight < 0.999f) {
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawBitmap(bundle.preview, matrix, basePaint)
            }
        }
        if (effectiveWeight <= 0.001f) return@Canvas

        // Bind albedo (color-managed) and raw normal/ORM maps only when the bundle or canvas size changes.
        if (bindingCache.bundle !== bundle || bindingCache.width != w || bindingCache.height != h) {
            albedoShader.setLocalMatrix(matrix)
            normalShader.setLocalMatrix(matrix)
            ormShader.setLocalMatrix(matrix)
            shader.setInputShader("uAlbedo", albedoShader)
            shader.setInputBuffer("uNormal", normalShader)
            shader.setInputBuffer("uOrm", ormShader)
            bindingCache.bundle = bundle
            bindingCache.width = w
            bindingCache.height = h
        }

        val activeLight = (liveLightConfigProvider?.invoke() ?: lightConfig).sanitized()
        val runPom = pomEnabled && (inspectChannel != PbrInspectChannel.LIT || effectiveWeight >= ReaderSettings.POM_MIN_WEIGHT)

        shader.setFloatUniform("uResolution", w, h)
        shader.setFloatUniform("uRotYRad", (rotationYDegProvider() * PI / 180.0).toFloat())
        shader.setFloatUniform("uTiltXRad", (tiltXDegProvider() * PI / 180.0).toFloat())
        shader.setFloatUniform("uPivotX", pivotX)
        shader.setFloatUniform("uLightPos", activeLight.x, activeLight.y, activeLight.z)
        shader.setFloatUniform("uLightIntensity", activeLight.intensity)
        shader.setFloatUniform("uLightWarmth", activeLight.warmth)
        shader.setFloatUniform("uSheen", sheen)
        shader.setFloatUniform("uCoatRough", clearcoatRoughness)
        shader.setFloatUniform("uInspectMode", inspectChannel.modeIndex.toFloat())
        shader.setFloatUniform("uTexelStep", scale.coerceAtLeast(0.5f))
        shader.setFloatUniform("uPomEnabled", if (runPom) 1f else 0f)

        livePaint.shader = shader
        livePaint.alpha = (effectiveWeight * 255f).roundToInt().coerceIn(1, 255)
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, w, h, livePaint)
        }
    }
}

private const val COVER_PBR_AGSL = """
    uniform shader uAlbedo;
    uniform shader uNormal;
    uniform shader uOrm;
    uniform float2 uResolution;
    uniform float uRotYRad;
    uniform float uTiltXRad;
    uniform float uPivotX;
    uniform float3 uLightPos;
    uniform float uLightIntensity;
    uniform float uLightWarmth;
    uniform float uSheen;
    uniform float uCoatRough;
    uniform float uInspectMode;
    uniform float uTexelStep;
    uniform float uPomEnabled;

    float3 rotY(float3 v, float a) {
        float c = cos(a);
        float s = sin(a);
        return float3(c * v.x + s * v.z, v.y, -s * v.x + c * v.z);
    }

    float3 rotX(float3 v, float a) {
        float c = cos(a);
        float s = sin(a);
        return float3(v.x, c * v.y - s * v.z, s * v.y + c * v.z);
    }

    float3 cookTorrance(
        float3 N,
        float3 V,
        float3 L,
        float3 albedoLin,
        float3 F0,
        float roughness,
        float metallic,
        float clearcoat,
        float coatRough,
        float intensity
    ) {
        float NdotL = max(dot(N, L), 0.0);
        if (NdotL <= 0.0) return float3(0.0);
        float NdotV = max(dot(N, V), 0.001);
        float3 H = normalize(L + V);
        float NdotH = max(dot(N, H), 0.0);
        float VdotH = max(dot(V, H), 0.0);
        float alpha = max(roughness * roughness, 0.025);
        float a2 = alpha * alpha;
        float denom = NdotH * NdotH * (a2 - 1.0) + 1.0;
        float D = a2 / (3.14159265 * denom * denom + 0.0001);
        float k = ((roughness + 1.0) * (roughness + 1.0)) * 0.125;
        float G = (NdotV / (NdotV * (1.0 - k) + k)) * (NdotL / (NdotL * (1.0 - k) + k));
        float fPow = pow(clamp(1.0 - VdotH, 0.0, 1.0), 5.0);
        float3 F = F0 + (1.0 - F0) * fPow;
        float3 spec = (D * G / (4.0 * NdotV * NdotL + 0.0001)) * F;
        float3 kd = (1.0 - F) * (1.0 - metallic);
        float3 outCol = (kd * albedoLin * 0.31830989 + spec) * NdotL * intensity;
        if (clearcoat > 0.01) {
            float ca = max(coatRough * coatRough, 0.025);
            float ca2 = ca * ca;
            float cd = ca2 / (3.14159265 * pow(NdotH * NdotH * (ca2 - 1.0) + 1.0, 2.0) + 0.0001);
            float coatF = 0.04 + 0.96 * fPow;
            outCol += float3(cd * 0.25 * clearcoat * coatF * NdotL * intensity);
        }
        return outCol;
    }

    half4 main(float2 fragCoord) {
        float2 uv = fragCoord / max(uResolution, float2(1.0));
        float aspect = uResolution.x / max(uResolution.y, 1.0);
        float3 rel = float3((uv.x - uPivotX) * aspect, uv.y - 0.5, 0.0);
        float3 P = rotX(rotY(rel, uRotYRad), uTiltXRad) + float3((uPivotX - 0.5) * aspect, 0.0, 0.0);
        float3 V = normalize(float3(0.0, 0.0, 2.8) - P);

        // Lightweight 5-step Parallax Occlusion Mapping using height packed in uNormal.a (1 = flush, 0 = deepest carve).
        // Fade POM smoothly at steep grazing angles so ray steps never overshoot or blink across thin ornate lines.
        float3 Vt = normalize(rotY(rotX(V, -uTiltXRad), -uRotYRad));
        float grazingFade = smoothstep(0.22, 0.62, Vt.z);
        float2 pCoord = fragCoord;
        if (uPomEnabled > 0.5 && length(Vt.xy) > 0.015 && grazingFade > 0.01) {
            float maxParallaxPx = clamp(uResolution.x * 0.009, 1.5, 5.5) * grazingFade;
            float2 stepCoord = -(Vt.xy / max(Vt.z, 0.45)) * (maxParallaxPx * 0.2);
            float layerStep = 0.2;
            float curLayer = 0.0;
            float2 curCoord = fragCoord;
            float curDepth = 1.0 - float(uNormal.eval(curCoord).a);
            float2 prevCoord = curCoord;
            float prevDepth = curDepth;
            float prevLayer = curLayer;
            for (int i = 0; i < 5; i++) {
                if (curLayer < curDepth) {
                    prevCoord = curCoord;
                    prevDepth = curDepth;
                    prevLayer = curLayer;
                    curCoord += stepCoord;
                    curLayer += layerStep;
                    curDepth = 1.0 - float(uNormal.eval(curCoord).a);
                }
            }
            float afterD = curDepth - curLayer;
            float beforeD = prevDepth - prevLayer;
            float denomD = afterD - beforeD;
            float weight = (abs(denomD) > 0.0001) ? clamp(afterD / denomD, 0.0, 1.0) : 0.0;
            pCoord = mix(curCoord, prevCoord, weight);
        }

        // Anisotropic horizontal prefilter when Y-rotation foreshortens thin vertical ornate rules.
        float absCosY = abs(cos(uRotYRad));
        float horizSpread = clamp((1.0 / max(absCosY, 0.14) - 1.0) * 0.45, 0.0, 2.2) * uTexelStep;
        half4 aS;
        half4 oS;
        half4 nS;
        if (horizSpread > 0.12) {
            float2 dx = float2(horizSpread, 0.0);
            aS = uAlbedo.eval(pCoord - dx) * half(0.25) + uAlbedo.eval(pCoord) * half(0.50) + uAlbedo.eval(pCoord + dx) * half(0.25);
            oS = uOrm.eval(pCoord - dx) * half(0.25) + uOrm.eval(pCoord) * half(0.50) + uOrm.eval(pCoord + dx) * half(0.25);
            nS = uNormal.eval(pCoord - dx) * half(0.25) + uNormal.eval(pCoord) * half(0.50) + uNormal.eval(pCoord + dx) * half(0.25);
        } else {
            aS = uAlbedo.eval(pCoord);
            oS = uOrm.eval(pCoord);
            nS = uNormal.eval(pCoord);
        }

        // Hybrid normal: combine smooth material grain (uNormal.rg) with GPU-derived carved bevel from uNormal.a.
        // Soften bevel slope at grazing rotation angles to prevent single-pixel metallic sparkle/flashing.
        float hCenter = float(nS.a);
        float hL = float(uNormal.eval(pCoord - float2(uTexelStep, 0.0)).a);
        float hR = float(uNormal.eval(pCoord + float2(uTexelStep, 0.0)).a);
        float hU = float(uNormal.eval(pCoord - float2(0.0, uTexelStep)).a);
        float hD = float(uNormal.eval(pCoord + float2(0.0, uTexelStep)).a);
        float2 baseNxy = float2(nS.rg) * 2.0 - 1.0;
        float baseNz = sqrt(max(0.001, 1.0 - dot(baseNxy, baseNxy)));
        float bevelAtten = smoothstep(0.12, 0.55, absCosY);
        float2 bevelSlope = float2(hL - hR, hU - hD) * (1.95 * bevelAtten);
        float3 tN = normalize(float3(baseNxy / baseNz + bevelSlope, 1.0));

        if (uInspectMode > 0.5 && uInspectMode < 1.5) return half4(aS.rgb, half(1.0));
        if (uInspectMode >= 1.5 && uInspectMode < 2.5) return half4(half3(oS.g), half(1.0));
        if (uInspectMode >= 2.5 && uInspectMode < 3.5) return half4(half3(oS.b), half(1.0));
        if (uInspectMode >= 3.5 && uInspectMode < 4.5) return half4(half3(tN * 0.5 + 0.5), half(1.0));
        if (uInspectMode >= 4.5) return half4(half3(hCenter), half(1.0));

        float3 albedoLin = pow(float3(aS.rgb), float3(2.2));
        float3 N = normalize(rotX(rotY(tN, uRotYRad), uTiltXRad));
        float NdotV = max(dot(N, V), 0.001);

        float3 Lvec = uLightPos - P;
        float distSq = dot(Lvec, Lvec);
        float dist = max(sqrt(distSq), 0.001);
        float3 Lpoint = Lvec / dist;
        float attenuation = (1.35 * 1.35) / (distSq + 0.35);
        float3 lightColor = mix(float3(1.0, 1.0, 1.0), float3(1.0, 0.78, 0.52), clamp(uLightWarmth, 0.0, 1.0));

        // Directional heightfield micro-shadow from carved letter rim toward the reading lamp.
        float recessShadow = 1.0;
        if (hCenter < 0.98) {
            float3 Lt = normalize(rotY(rotX(Lpoint, -uTiltXRad), -uRotYRad));
            float xyLen = length(Lt.xy);
            if (xyLen > 0.001 && Lt.z > 0.0) {
                float2 lDir2 = Lt.xy / xyLen;
                float h1 = float(uNormal.eval(pCoord + lDir2 * (uTexelStep * 1.35)).a);
                float h2 = float(uNormal.eval(pCoord + lDir2 * (uTexelStep * 2.85)).a);
                float occ = max(max(h1 - hCenter, 0.0), max(h2 - hCenter, 0.0) * 0.85);
                recessShadow = clamp(1.0 - occ * 1.45, 0.28, 1.0);
            }
        }
        float pointIntensity = uLightIntensity * attenuation * recessShadow;

        float3 Lfill = normalize(float3(-0.45, 0.30, 0.85));
        float3 fillColor = float3(0.88, 0.93, 1.0);

        float ao = float(oS.r);
        float baseRoughness = float(oS.g);
        float roughness = clamp(baseRoughness + (1.0 - absCosY) * 0.18, 0.08, 1.0);
        float metallic = float(oS.b);
        float clearcoat = float(nS.b);

        float3 F0 = mix(float3(0.04), albedoLin, metallic);
        float3 col = albedoLin * (0.22 * (1.0 - metallic)) * ao;

        float3 R = reflect(-V, N);
        float envBand = 0.5 + 0.5 * clamp(dot(R, Lpoint), -1.0, 1.0);
        float envSpec = (0.28 + (1.0 - roughness) * (0.35 + 0.45 * envBand * envBand)) * metallic * (0.65 + 0.35 * recessShadow);
        col += F0 * envSpec * mix(float3(0.92, 0.95, 1.0), lightColor, envBand);

        col += cookTorrance(N, V, Lpoint, albedoLin, F0, roughness, metallic, clearcoat, uCoatRough, pointIntensity) * lightColor;
        col += cookTorrance(N, V, Lfill, albedoLin, F0, roughness, metallic, clearcoat, uCoatRough, 0.42) * fillColor;

        float sheenRim = pow(clamp(1.0 - NdotV, 0.0, 1.0), 4.0) * uSheen * (1.0 - metallic) * 0.25;
        col += sheenRim * mix(float3(1.0), lightColor, 0.5);

        col = col / (1.0 + col * 0.55);
        col = pow(clamp(col, 0.0, 1.0), float3(1.0 / 2.2));
        return half4(half3(col), half(1.0));
    }
"""
