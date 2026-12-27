package com.linleon.reader.feature.library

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
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import com.linleon.reader.model.Book
import com.linleon.reader.model.BookCoverStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.PI

/** Selects which PBR map channel is displayed on the live 3D cover mesh/preview. */
enum class PbrInspectChannel(
    val modeIndex: Int,
) {
    LIT(0),
    ALBEDO(1),
    ROUGHNESS(2),
    METALLIC(3),
    NORMAL(4),
}

/**
 * Real-time GPU Cook-Torrance microfacet PBR surface for customizable covers.
 * - API 33+: executes [COVER_PBR_AGSL] via `RuntimeShader`, rotating tangent normals and key/fill
 *   reflections live with [rotationYDegProvider] and [tiltXDegProvider] without recomposing.
 * - API 26–32: displays the cached rest-angle pre-lit preview bitmap.
 */
@Composable
fun PbrBookCoverSurface(
    book: Book,
    bgColor: Color,
    fgColor: Color,
    coverStyle: BookCoverStyle,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    rotationYDegProvider: () -> Float = { 0f },
    tiltXDegProvider: () -> Float = { 0f },
    inspectChannel: PbrInspectChannel = PbrInspectChannel.LIT,
    persistToDisk: Boolean = true,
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
    var bundle by remember(cacheKey) { mutableStateOf(GeneratedCoverCache.getPbrMemory(cacheKey)) }
    if (bundle == null) {
        LaunchedEffect(cacheKey, context, persistToDisk) {
            val fromDisk = withContext(Dispatchers.IO) { GeneratedCoverCache.getPbrDisk(context, cacheKey) }
            if (fromDisk != null) {
                if (isActive) bundle = fromDisk
                return@LaunchedEffect
            }
            CoverMaterialCache.ensureReady(context)
            if (!isActive) return@LaunchedEffect
            val rendered =
                withContext(Dispatchers.Default) {
                    val tile = CoverMaterialCache.pbrTile(resolvedMaterial)
                    BookCoverPbrRenderer.renderBundle(request, tile)
                }
            if (!isActive) {
                rendered.albedo.recycle()
                rendered.normal.recycle()
                rendered.orm.recycle()
                rendered.coat.recycle()
                rendered.preview.recycle()
                return@LaunchedEffect
            }
            val stored =
                withContext(Dispatchers.IO) {
                    GeneratedCoverCache.putPbr(context, cacheKey, rendered, persistToDisk = persistToDisk)
                }
            bundle = stored
        }
    }

    val loaded = bundle
    val pbrReady = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && loaded != null
    LaunchedEffect(pbrReady) { onPbrShaderActive(pbrReady) }

    Box(
        modifier =
            modifier
                .background(bgColor)
                .semantics { text = AnnotatedString(book.effectiveTitle) },
    ) {
        if (loaded == null) {
            Box(modifier = Modifier.fillMaxSize().background(bgColor))
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            AgslPbrCanvas(
                bundle = loaded,
                sheen = resolvedMaterial.pbrParams.sheen,
                clearcoatRoughness = resolvedMaterial.pbrParams.clearcoatRoughness,
                rotationYDegProvider = rotationYDegProvider,
                tiltXDegProvider = tiltXDegProvider,
                inspectChannel = inspectChannel,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Image(
                bitmap = loaded.previewImage,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Medium,
                modifier = Modifier.fillMaxSize(),
            )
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
    inspectChannel: PbrInspectChannel,
    modifier: Modifier = Modifier,
) {
    val shader = remember(bundle) { runCatching { RuntimeShader(COVER_PBR_AGSL) }.getOrNull() }
    val albedoShader =
        remember(bundle) {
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
    val coatShader =
        remember(bundle) {
            BitmapShader(bundle.coat, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
    val paint = remember(shader) { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val matrix = remember { Matrix() }

    if (shader == null) {
        Image(
            bitmap = bundle.previewImage,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
        return
    }

    Canvas(modifier = modifier) {
        val w = size.width.coerceAtLeast(1f)
        val h = size.height.coerceAtLeast(1f)
        matrix.reset()
        matrix.setScale(w / bundle.albedo.width.toFloat(), h / bundle.albedo.height.toFloat())
        albedoShader.setLocalMatrix(matrix)
        normalShader.setLocalMatrix(matrix)
        ormShader.setLocalMatrix(matrix)
        coatShader.setLocalMatrix(matrix)

        shader.setInputShader("uAlbedo", albedoShader)
        shader.setInputShader("uNormal", normalShader)
        shader.setInputShader("uOrm", ormShader)
        shader.setInputShader("uCoat", coatShader)
        shader.setFloatUniform("uResolution", w, h)
        shader.setFloatUniform("uRotYRad", (rotationYDegProvider() * PI / 180.0).toFloat())
        shader.setFloatUniform("uTiltXRad", (tiltXDegProvider() * PI / 180.0).toFloat())
        shader.setFloatUniform("uSheen", sheen)
        shader.setFloatUniform("uCoatRough", clearcoatRoughness)
        shader.setFloatUniform("uInspectMode", inspectChannel.modeIndex.toFloat())

        paint.shader = shader
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, w, h, paint)
        }
    }
}

private const val COVER_PBR_AGSL = """
    uniform shader uAlbedo;
    uniform shader uNormal;
    uniform shader uOrm;
    uniform shader uCoat;
    uniform float2 uResolution;
    uniform float uRotYRad;
    uniform float uTiltXRad;
    uniform float uSheen;
    uniform float uCoatRough;
    uniform float uInspectMode;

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
        half4 aS = uAlbedo.eval(fragCoord);
        half4 nS = uNormal.eval(fragCoord);
        half4 oS = uOrm.eval(fragCoord);
        half4 cS = uCoat.eval(fragCoord);

        if (uInspectMode > 0.5 && uInspectMode < 1.5) return half4(aS.rgb, half(1.0));
        if (uInspectMode >= 1.5 && uInspectMode < 2.5) return half4(half3(oS.g), half(1.0));
        if (uInspectMode >= 2.5 && uInspectMode < 3.5) return half4(half3(oS.b), half(1.0));
        if (uInspectMode >= 3.5) return half4(nS.rgb, half(1.0));

        float3 albedoLin = pow(float3(aS.rgb), float3(2.2));
        float3 tN = normalize(float3(nS.rgb) * 2.0 - 1.0);
        float3 N = normalize(rotX(rotY(tN, uRotYRad), uTiltXRad));
        float3 V = float3(0.0, 0.0, 1.0);

        float ao = float(oS.r);
        float roughness = float(oS.g);
        float metallic = float(oS.b);
        float clearcoat = float(cS.r);

        float3 F0 = mix(float3(0.04), albedoLin, metallic);
        float3 Lkey = normalize(float3(0.32, -0.36, 0.88));
        float3 Lfill = normalize(float3(-0.48, -0.18, 0.86));
        float3 Lrim = normalize(float3(0.0, -0.75, 0.66));

        float3 col = albedoLin * (0.28 * (1.0 - metallic)) * ao;
        float envSpec = (0.36 + (1.0 - roughness) * 0.44) * metallic;
        col += F0 * envSpec;
        col += cookTorrance(N, V, Lkey, albedoLin, F0, roughness, metallic, clearcoat, uCoatRough, 2.05);
        col += cookTorrance(N, V, Lfill, albedoLin, F0, roughness, metallic, clearcoat, uCoatRough, 0.72);
        col += cookTorrance(N, V, Lrim, albedoLin, F0, roughness, metallic, clearcoat, uCoatRough, 0.48);

        float NdotV = max(dot(N, V), 0.0);
        float sheenRim = pow(1.0 - NdotV, 4.0) * uSheen * (1.0 - metallic) * 0.28;
        col += float3(sheenRim);

        col = col / (1.0 + col * 0.55);
        col = pow(clamp(col, 0.0, 1.0), float3(1.0 / 2.2));
        return half4(half3(col), half(1.0));
    }
"""
