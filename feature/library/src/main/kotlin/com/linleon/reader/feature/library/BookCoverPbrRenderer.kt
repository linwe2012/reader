package com.linleon.reader.feature.library

import android.graphics.Bitmap
import android.graphics.Color
import com.linleon.reader.model.BookCoverBinding
import com.linleon.reader.model.BookCoverFrame
import com.linleon.reader.model.BookCoverTextLayout
import com.linleon.reader.model.CoverLightConfig
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** Synchronized 5-map PBR bundle (`albedo`, `normal`, `orm`, `coat`, `preview`) matching the GPU AGSL shader. */
internal class PbrCoverBitmaps(
    val albedo: Bitmap,
    val normal: Bitmap,
    val orm: Bitmap,
    val coat: Bitmap,
    val preview: Bitmap,
)

/**
 * Synthesizes physically based cover maps from [BookCoverRenderer] and [PbrMaterialTile]:
 * - `albedo`: unlit base color modulated subtly by material micro-tone
 * - `normal`: tangent-space OpenGL normal for smooth material micro-grain and binding curvature
 * - `orm`: opaque packed RGB (`R = AO`, `G = Roughness`, `B = Metallic`, `A = 255`) to avoid alpha premultiplication
 * - `coat`: opaque packed RGB (`R = Clearcoat`, `G = Normalized Height/Depth [1=flush, 0=deepest carve]`, `B = 0`)
 * - `preview`: CPU Cook-Torrance GGX evaluation at rest angle (`rotY = 0`) including carved bevel + recess shadow
 *
 * Also models Obi belly-band physics: the bottom 32% band resets to matte paper and flattens the
 * underlying spine ridge normal.
 */
internal object BookCoverPbrRenderer {
    private const val OBI_BAND_TOP_FRAC = 0.68f
    private const val TRIBAND_TOP_FRAC = 0.24f
    private const val TRIBAND_BOT_FRAC = 0.78f
    private const val MATTE_PAPER_ROUGHNESS = 0.88f
    private const val SPOT_UV_ROUGHNESS = 0.16f
    private const val SPOT_UV_CLEARCOAT = 0.88f
    private const val RIBBON_ROUGHNESS = 0.76f
    private const val INV_PI = 1f / PI.toFloat()
    private const val LINEAR_LUT_SIZE = 1024
    private const val BEVEL_SLOPE_STRENGTH = 1.95f
    private const val RECESS_SHADOW_STRENGTH = 1.45f
    private const val RECESS_SHADOW_FLOOR = 0.28f

    // Precomputed gamma LUTs eliminate 6 Math.pow() calls per pixel in the CPU rest-angle shader.
    private val SRGB_TO_LINEAR = FloatArray(256) { (it / 255f).pow(2.2f) }
    private val LINEAR_TO_SRGB =
        IntArray(LINEAR_LUT_SIZE + 1) {
            ((it.toFloat() / LINEAR_LUT_SIZE).pow(1f / 2.2f) * 255f).toInt().coerceIn(0, 255)
        }

    // Soft opposite cool fill direction matching the live AGSL shader.
    private val FILL_DIR = normalize3(-0.45f, 0.30f, 0.85f)

    /** Limits concurrent CPU cover renders so scrolling/customizer never starves UI/RenderThread. */
    internal val renderSemaphore = kotlinx.coroutines.sync.Semaphore(permits = 2)

    /** Cheap preview-only render path for library shelf tiles and preset thumbnails (avoids 3 extra PBR bitmaps). */
    fun renderPreviewOnly(
        request: CoverRenderRequest,
        tile: PbrMaterialTile?,
    ): Bitmap = renderInternal(request, tile, emitMaps = false).preview

    fun renderBundle(
        request: CoverRenderRequest,
        tile: PbrMaterialTile?,
    ): PbrCoverBitmaps = renderInternal(request, tile, emitMaps = true)

    private fun renderInternal(
        request: CoverRenderRequest,
        tile: PbrMaterialTile?,
        emitMaps: Boolean,
    ): PbrCoverBitmaps {
        val w = request.widthPx.coerceAtLeast(64)
        val h = request.heightPx.coerceAtLeast(96)
        val count = w * h
        val style = request.style
        val material = style.resolveMaterial()
        val params = material.pbrParams

        val albedoBmp = BookCoverRenderer.render(request, includeRelief = false)
        val masks = BookCoverRenderer.renderPbrMasks(request)

        val albedoPx = IntArray(count)
        val giltPx = IntArray(count)
        val titlePx = IntArray(count)
        val patPx = masks.patternMask?.let { IntArray(count).also { arr -> it.getPixels(arr, 0, w, 0, 0, w, h) } }
        albedoBmp.getPixels(albedoPx, 0, w, 0, 0, w, h)
        masks.giltMask.getPixels(giltPx, 0, w, 0, 0, w, h)
        masks.titleMask.getPixels(titlePx, 0, w, 0, 0, w, h)

        val isObi = style.textLayout == BookCoverTextLayout.OBI
        val isTriband = style.frame == BookCoverFrame.TRIBAND
        val isGlassFrame = style.frame == BookCoverFrame.GLASS
        val isStitched = style.binding == BookCoverBinding.STITCHED
        val isHardcover = style.binding == BookCoverBinding.HARDCOVER

        // Normalized heightfield in [0, 1]: 1.0 = flush cover surface, lower = deeper carved recess.
        val height01Field = FloatArray(count)
        for (y in 0 until h) {
            val yf = y.toFloat() / h
            val inObiBand = isObi && yf >= OBI_BAND_TOP_FRAC
            val rowOff = y * w
            for (x in 0 until w) {
                val xf = x.toFloat() / w
                val i = rowOff + x
                val titleA = ((titlePx[i] ushr 24) and 0xFF) / 255f
                val giltA = ((giltPx[i] ushr 24) and 0xFF) / 255f
                val patA = patPx?.let { ((it[i] ushr 24) and 0xFF) / 255f } ?: 0f
                val grooveRecess =
                    if (!inObiBand && isHardcover && xf in 0.06f..0.085f) {
                        val grooveNorm = ((xf - 0.0725f) / 0.0125f).coerceIn(-1f, 1f)
                        (1f - grooveNorm * grooveNorm) * 0.34f
                    } else {
                        0f
                    }
                val rawDepth = (titleA * 0.58f + giltA * 0.30f + patA * 0.36f + grooveRecess).coerceIn(0f, 1f)
                val scaledDepth =
                    when {
                        inObiBand -> rawDepth * 0.12f
                        style.showRibbon && isInRibbon(xf, yf, request.compact) -> rawDepth * 0.35f
                        else -> rawDepth
                    }
                height01Field[i] = 1f - scaledDepth
            }
        }

        val outAlbedo = if (emitMaps) IntArray(count) else null
        val outNormal = if (emitMaps) IntArray(count) else null
        val outOrm = if (emitMaps) IntArray(count) else null
        val outCoat = if (emitMaps) IntArray(count) else null
        val outPreview = IntArray(count)

        val tileSample = FloatArray(5)
        val lightAccum = FloatArray(3)
        val lightConfig = request.lightConfig.sanitized()
        val aspect = w.toFloat() / h.toFloat().coerceAtLeast(1f)
        val lcR = 1f
        val lcG = 1f - 0.22f * lightConfig.warmth
        val lcB = 1f - 0.48f * lightConfig.warmth

        for (y in 0 until h) {
            val yf = y.toFloat() / h
            val inObiBand = isObi && yf >= OBI_BAND_TOP_FRAC
            val inTribandPaper = isTriband && yf in TRIBAND_TOP_FRAC..TRIBAND_BOT_FRAC
            val up = max(0, y - 1)
            val dn = if (y + 1 < h) y + 1 else h - 1

            for (x in 0 until w) {
                val xf = x.toFloat() / w
                val idx = y * w + x
                val lt = if (x > 0) x - 1 else 0
                val rt = if (x + 1 < w) x + 1 else w - 1

                val inRibbon = style.showRibbon && isInRibbon(xf, yf, request.compact)
                val baseColor = albedoPx[idx]
                var aR = Color.red(baseColor) / 255f
                var aG = Color.green(baseColor) / 255f
                var aB = Color.blue(baseColor) / 255f

                // Material micro-tone & base PBR channels (non-tiled full-cover UV for leather; smooth tiled for cloth)
                var nx = 0f
                var ny = 0f
                var rough = params.roughness
                var ao = 1f
                var microTone = 0f
                if (tile != null) {
                    if (tile.tiled) {
                        val u = (x.toFloat() * 0.667f) / tile.width
                        val v = (y.toFloat() * 0.667f) / tile.height
                        tile.sampleBilinear(u, v, tileSample)
                    } else {
                        tile.sampleBilinear(xf, yf, tileSample)
                    }
                    nx = tileSample[0]
                    ny = tileSample[1]
                    rough = tileSample[2]
                    ao = 1f - (1f - tileSample[3]) * params.aoStrength
                    microTone = tileSample[4]
                }
                var metallic = params.metallic
                var clearcoat = params.clearcoat

                if (!inObiBand && !inTribandPaper && !inRibbon) {
                    aR = (aR + microTone * 0.55f).coerceIn(0f, 1f)
                    aG = (aG + microTone * 0.55f).coerceIn(0f, 1f)
                    aB = (aB + microTone * 0.55f).coerceIn(0f, 1f)
                }

                // Obi belly-band physics: matte paper + flattened spine ridge underneath
                if (inObiBand) {
                    nx *= 0.14f
                    ny *= 0.14f
                    rough = MATTE_PAPER_ROUGHNESS
                    metallic = 0f
                    clearcoat = 0f
                    ao = 0.96f
                } else if (inTribandPaper) {
                    nx *= 0.25f
                    ny *= 0.25f
                    rough = MATTE_PAPER_ROUGHNESS
                    metallic = 0f
                    clearcoat = 0f
                } else if (inRibbon) {
                    nx *= 0.35f
                    ny *= 0.35f
                    rough = RIBBON_ROUGHNESS
                    metallic = 0f
                    clearcoat = 0f
                } else if (isGlassFrame) {
                    rough = 0.24f
                    clearcoat = max(clearcoat, 0.68f)
                }

                // Binding macro normal relief (skipped beneath smooth Obi band)
                if (!inObiBand) {
                    if (isHardcover && xf in 0.06f..0.085f) {
                        val grooveDist = (xf - 0.072f) / 0.013f
                        nx += grooveDist * 0.58f
                        ao *= (0.76f + 0.24f * (grooveDist * grooveDist).coerceIn(0f, 1f))
                    } else if (isStitched && xf in 0.095f..0.125f) {
                        nx += ((xf - 0.11f) / 0.015f) * 0.36f
                        ao *= 0.84f
                    }
                }

                // Unified cavity AO inside carved text, gilt rules, blind-emboss pattern, and hinge recess
                val height01 = height01Field[idx]
                val recessDepth = 1f - height01
                if (recessDepth > 0.02f) {
                    ao *= (1f - recessDepth * 0.32f)
                }

                // Spot-UV title ink: glossy varnish over title without making it metallic
                val titleAlpha = ((titlePx[idx] ushr 24) and 0xFF) / 255f
                if (style.spotUvTitle && titleAlpha > 0.15f && !inObiBand) {
                    rough = rough * (1f - titleAlpha) + SPOT_UV_ROUGHNESS * titleAlpha
                    clearcoat = max(clearcoat, SPOT_UV_CLEARCOAT * titleAlpha)
                }

                // Metallic Gold Foil: ornate border, filigree, leather gilt rule, gold motif & gilt text.
                // Boost partial alpha from hairline gilt strokes so foil stamping remains crisp metallic gold.
                val rawGilt =
                    if (style.goldFoilEnabled) {
                        (((giltPx[idx] ushr 24) and 0xFF) / 255f * 1.65f).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                val textGilt =
                    if (style.goldFoilEnabled && masks.isGiltTextLayout) {
                        (titleAlpha * 1.35f).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                val giltMask = max(rawGilt, textGilt)
                if (giltMask > 0.12f && !inObiBand && !inRibbon) {
                    rough = rough * (1f - giltMask) + params.foilRoughness * giltMask
                    metallic = max(metallic, params.foilMetallic * giltMask)
                    clearcoat = max(clearcoat, params.foilClearcoat * giltMask)
                    aR = aR * (1f - giltMask) + 0.89f * giltMask
                    aG = aG * (1f - giltMask) + 0.75f * giltMask
                    aB = aB * (1f - giltMask) + 0.47f * giltMask
                }

                // Export smooth material-grain normal to uNormal; GPU derives carved bevel from uCoat.g.
                val baseInvLen = 1f / sqrt(nx * nx + ny * ny + 1f)
                if (emitMaps) {
                    val bnx = nx * baseInvLen
                    val bny = ny * baseInvLen
                    val bnz = baseInvLen
                    outAlbedo!![idx] = rgbByte(aR, aG, aB)
                    outNormal!![idx] = rgbByte(bnx * 0.5f + 0.5f, bny * 0.5f + 0.5f, bnz * 0.5f + 0.5f)
                    outOrm!![idx] = rgbByte(ao, rough, metallic)
                    outCoat!![idx] = rgbByte(clearcoat, height01, 0f)
                }

                // Physically carved-in (debossed) bevel slope for rest-angle preview matching GPU AGSL.
                val dhx = (height01Field[y * w + lt] - height01Field[y * w + rt]) * BEVEL_SLOPE_STRENGTH
                val dhy = (height01Field[up * w + x] - height01Field[dn * w + x]) * BEVEL_SLOPE_STRENGTH
                val cnx = nx + dhx
                val cny = ny + dhy
                val invLen = 1f / sqrt(cnx * cnx + cny * cny + 1f)
                val nnx = cnx * invLen
                val nny = cny * invLen
                val nnz = invLen

                val px = ((x + 0.5f) / w - 0.5f) * aspect
                val py = (y + 0.5f) / h - 0.5f
                val recessShadow =
                    if (recessDepth > 0.02f) {
                        computeRecessShadow(
                            height01Field = height01Field,
                            w = w,
                            h = h,
                            x = x,
                            y = y,
                            h0 = height01,
                            lx = lightConfig.x - px,
                            ly = lightConfig.y - py,
                            lz = lightConfig.z,
                        )
                    } else {
                        1f
                    }

                outPreview[idx] =
                    shadeRestPixel(
                        px = px,
                        py = py,
                        aR = aR,
                        aG = aG,
                        aB = aB,
                        nx = nnx,
                        ny = nny,
                        nz = nnz,
                        ao = ao,
                        roughness = rough,
                        metallic = metallic,
                        clearcoat = clearcoat,
                        sheen = if (inObiBand || inTribandPaper) 0.10f else params.sheen,
                        clearcoatRoughness = params.clearcoatRoughness,
                        lightConfig = lightConfig,
                        lcR = lcR,
                        lcG = lcG,
                        lcB = lcB,
                        recessShadow = recessShadow,
                        accum = lightAccum,
                    )
            }
        }

        masks.giltMask.recycle()
        masks.titleMask.recycle()
        masks.patternMask?.recycle()
        albedoBmp.recycle()

        val previewOut = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { setHasMipMap(true) }
        previewOut.setPixels(outPreview, 0, w, 0, 0, w, h)
        if (!emitMaps) {
            return PbrCoverBitmaps(
                albedo = previewOut,
                normal = previewOut,
                orm = previewOut,
                coat = previewOut,
                preview = previewOut,
            )
        }
        val albedoOut = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { setHasMipMap(true) }
        albedoOut.setPixels(outAlbedo!!, 0, w, 0, 0, w, h)
        val normalOut = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        normalOut.setPixels(outNormal!!, 0, w, 0, 0, w, h)
        val ormOut = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        ormOut.setPixels(outOrm!!, 0, w, 0, 0, w, h)
        val coatOut = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        coatOut.setPixels(outCoat!!, 0, w, 0, 0, w, h)
        return PbrCoverBitmaps(
            albedo = albedoOut,
            normal = normalOut,
            orm = ormOut,
            coat = coatOut,
            preview = previewOut,
        )
    }

    private fun isInRibbon(
        xf: Float,
        yf: Float,
        compact: Boolean,
    ): Boolean {
        val rw = if (compact) 0.085f else 0.072f
        val rh = if (compact) 0.165f else 0.155f
        return xf in 0.78f..(0.78f + rw) && yf in 0f..rh
    }

    @Suppress("LongParameterList")
    private fun computeRecessShadow(
        height01Field: FloatArray,
        w: Int,
        h: Int,
        x: Int,
        y: Int,
        h0: Float,
        lx: Float,
        ly: Float,
        lz: Float,
    ): Float {
        val xyLen = sqrt(lx * lx + ly * ly)
        if (xyLen < 1e-4f || lz <= 0f) return 1f
        val dx = lx / xyLen
        val dy = ly / xyLen
        val x1 = (x + dx * 1.35f).toInt().coerceIn(0, w - 1)
        val y1 = (y + dy * 1.35f).toInt().coerceIn(0, h - 1)
        val x2 = (x + dx * 2.85f).toInt().coerceIn(0, w - 1)
        val y2 = (y + dy * 2.85f).toInt().coerceIn(0, h - 1)
        val occ1 = (height01Field[y1 * w + x1] - h0).coerceAtLeast(0f)
        val occ2 = (height01Field[y2 * w + x2] - h0).coerceAtLeast(0f) * 0.85f
        val occ = max(occ1, occ2)
        return (1f - occ * RECESS_SHADOW_STRENGTH).coerceIn(RECESS_SHADOW_FLOOR, 1f)
    }

    @Suppress("LongParameterList")
    private fun shadeRestPixel(
        px: Float,
        py: Float,
        aR: Float,
        aG: Float,
        aB: Float,
        nx: Float,
        ny: Float,
        nz: Float,
        ao: Float,
        roughness: Float,
        metallic: Float,
        clearcoat: Float,
        sheen: Float,
        clearcoatRoughness: Float,
        lightConfig: CoverLightConfig,
        lcR: Float,
        lcG: Float,
        lcB: Float,
        recessShadow: Float,
        accum: FloatArray,
    ): Int {
        val ar = SRGB_TO_LINEAR[(aR * 255f).toInt().coerceIn(0, 255)]
        val ag = SRGB_TO_LINEAR[(aG * 255f).toInt().coerceIn(0, 255)]
        val ab = SRGB_TO_LINEAR[(aB * 255f).toInt().coerceIn(0, 255)]

        // Perspective view vector from camera at (0, 0, 2.8) to rest-pose surface point (px, py, 0).
        val vLen = sqrt(px * px + py * py + 2.8f * 2.8f).coerceAtLeast(1e-5f)
        val vx = -px / vLen
        val vy = -py / vLen
        val vz = 2.8f / vLen
        val nDotV = max(nx * vx + ny * vy + nz * vz, 0.001f)

        // True 3D reading-lamp point light.
        val lvx = lightConfig.x - px
        val lvy = lightConfig.y - py
        val lvz = lightConfig.z
        val distSq = lvx * lvx + lvy * lvy + lvz * lvz
        val dist = max(sqrt(distSq), 0.001f)
        val lpx = lvx / dist
        val lpy = lvy / dist
        val lpz = lvz / dist
        val attenuation = (1.35f * 1.35f) / (distSq + 0.35f)
        val pointIntensity = lightConfig.intensity * attenuation * recessShadow

        val invMetal = 1f - metallic
        val f0r = 0.04f * invMetal + ar * metallic
        val f0g = 0.04f * invMetal + ag * metallic
        val f0b = 0.04f * invMetal + ab * metallic

        // Directional studio reflection band for metallic foil.
        val rx = 2f * nDotV * nx - vx
        val ry = 2f * nDotV * ny - vy
        val rz = 2f * nDotV * nz - vz
        val envBand = 0.5f + 0.5f * (rx * lpx + ry * lpy + rz * lpz).coerceIn(-1f, 1f)
        val envSpec =
            (0.28f + (1f - roughness) * (0.35f + 0.45f * envBand * envBand)) *
                metallic *
                (0.65f + 0.35f * recessShadow)
        val envR = 0.92f + (lcR - 0.92f) * envBand
        val envG = 0.95f + (lcG - 0.95f) * envBand
        val envB = 1.00f + (lcB - 1.00f) * envBand

        val ambScale = 0.22f * invMetal * ao
        val uRim = (1f - nDotV).coerceIn(0f, 1f)
        val uRim2 = uRim * uRim
        val rim = uRim2 * uRim2 * sheen * invMetal * 0.25f

        accum[0] = ar * ambScale + f0r * envSpec * envR + rim * (0.5f + 0.5f * lcR)
        accum[1] = ag * ambScale + f0g * envSpec * envG + rim * (0.5f + 0.5f * lcG)
        accum[2] = ab * ambScale + f0b * envSpec * envB + rim * (0.5f + 0.5f * lcB)

        val alpha = max(roughness * roughness, 0.03f)
        val a2 = alpha * alpha
        val k = ((roughness + 1f) * (roughness + 1f)) * 0.125f
        val gV = nDotV / (nDotV * (1f - k) + k)

        addCookTorrance(
            accum,
            nx,
            ny,
            nz,
            vx,
            vy,
            vz,
            lpx,
            lpy,
            lpz,
            lcR,
            lcG,
            lcB,
            nDotV,
            ar,
            ag,
            ab,
            f0r,
            f0g,
            f0b,
            a2,
            k,
            gV,
            invMetal,
            clearcoat,
            clearcoatRoughness,
            pointIntensity,
        )
        addCookTorrance(
            accum,
            nx,
            ny,
            nz,
            vx,
            vy,
            vz,
            FILL_DIR[0],
            FILL_DIR[1],
            FILL_DIR[2],
            0.88f,
            0.93f,
            1.0f,
            nDotV,
            ar,
            ag,
            ab,
            f0r,
            f0g,
            f0b,
            a2,
            k,
            gV,
            invMetal,
            clearcoat,
            clearcoatRoughness,
            0.42f,
        )

        val tR = (accum[0] / (1f + accum[0] * 0.55f)).coerceIn(0f, 1f)
        val tG = (accum[1] / (1f + accum[1] * 0.55f)).coerceIn(0f, 1f)
        val tB = (accum[2] / (1f + accum[2] * 0.55f)).coerceIn(0f, 1f)
        return Color.rgb(
            LINEAR_TO_SRGB[(tR * LINEAR_LUT_SIZE).toInt()],
            LINEAR_TO_SRGB[(tG * LINEAR_LUT_SIZE).toInt()],
            LINEAR_TO_SRGB[(tB * LINEAR_LUT_SIZE).toInt()],
        )
    }

    @Suppress("LongParameterList")
    private fun addCookTorrance(
        accum: FloatArray,
        nx: Float,
        ny: Float,
        nz: Float,
        vx: Float,
        vy: Float,
        vz: Float,
        lx: Float,
        ly: Float,
        lz: Float,
        lightR: Float,
        lightG: Float,
        lightB: Float,
        nDotV: Float,
        ar: Float,
        ag: Float,
        ab: Float,
        f0r: Float,
        f0g: Float,
        f0b: Float,
        a2: Float,
        k: Float,
        gV: Float,
        invMetal: Float,
        clearcoat: Float,
        clearcoatRoughness: Float,
        intensity: Float,
    ) {
        val nDotL = nx * lx + ny * ly + nz * lz
        if (nDotL <= 0f) return
        val hrx = lx + vx
        val hry = ly + vy
        val hrz = lz + vz
        val hLen = sqrt(hrx * hrx + hry * hry + hrz * hrz).coerceAtLeast(1e-5f)
        val hx = hrx / hLen
        val hy = hry / hLen
        val hz = hrz / hLen
        val nDotH = (nx * hx + ny * hy + nz * hz).coerceAtLeast(0f)
        val vDotH = (vx * hx + vy * hy + vz * hz).coerceAtLeast(0f)
        val fresnelTerm = pow5((1f - vDotH).coerceIn(0f, 1f))
        val nDotH2 = nDotH * nDotH
        val denom = nDotH2 * (a2 - 1f) + 1f
        val d = a2 / (PI.toFloat() * denom * denom + 1e-4f)
        val g = gV * (nDotL / (nDotL * (1f - k) + k))
        val fr = f0r + (1f - f0r) * fresnelTerm
        val fg = f0g + (1f - f0g) * fresnelTerm
        val fb = f0b + (1f - f0b) * fresnelTerm
        val s = (d * g / (4f * nDotV * nDotL + 1e-4f)) * nDotL * intensity
        val kd = invMetal * nDotL * INV_PI * intensity
        var cr = kd * (1f - fr) * ar + fr * s
        var cg = kd * (1f - fg) * ag + fg * s
        var cb = kd * (1f - fb) * ab + fb * s
        if (clearcoat > 0.01f) {
            val ca = max(clearcoatRoughness * clearcoatRoughness, 0.025f)
            val ca2 = ca * ca
            val cdDenom = nDotH2 * (ca2 - 1f) + 1f
            val cd = ca2 / (PI.toFloat() * cdDenom * cdDenom + 1e-4f)
            val coatSpec = cd * 0.25f * clearcoat * (0.04f + 0.96f * fresnelTerm) * nDotL * intensity
            cr += coatSpec
            cg += coatSpec
            cb += coatSpec
        }
        accum[0] += cr * lightR
        accum[1] += cg * lightG
        accum[2] += cb * lightB
    }

    private fun pow5(x: Float): Float {
        val x2 = x * x
        return x2 * x2 * x
    }

    private fun normalize3(
        x: Float,
        y: Float,
        z: Float,
    ): FloatArray {
        val len = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-5f)
        return floatArrayOf(x / len, y / len, z / len)
    }

    private fun rgbByte(
        r: Float,
        g: Float,
        b: Float,
    ): Int = Color.rgb(toByte(r), toByte(g), toByte(b))

    private fun toByte(value: Float): Int = (value.coerceIn(0f, 1f) * 255f).toInt()
}
