package com.linleon.reader.feature.library

import android.graphics.Bitmap
import android.graphics.Color
import com.linleon.reader.model.BookCoverBinding
import com.linleon.reader.model.BookCoverFrame
import com.linleon.reader.model.BookCoverTextLayout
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
 * - `normal`: tangent-space OpenGL normal combining material grain + relief/deboss/stitch/rib gradients
 * - `orm`: opaque packed RGB (`R = AO`, `G = Roughness`, `B = Metallic`, `A = 255`) to avoid alpha premultiplication
 * - `coat`: opaque grayscale clearcoat intensity (`R = G = B = Clearcoat`, `A = 255`)
 * - `preview`: CPU Cook-Torrance GGX evaluation at rest angle (`rotY = 0`)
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

    fun renderBundle(
        request: CoverRenderRequest,
        tile: PbrMaterialTile?,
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

        val heightField = FloatArray(count)
        for (i in 0 until count) {
            val titleA = ((titlePx[i] ushr 24) and 0xFF) / 255f
            val patA = patPx?.let { ((it[i] ushr 24) and 0xFF) / 255f } ?: 0f
            heightField[i] = -(titleA * 0.42f) - (patA * 0.34f)
        }

        val outAlbedo = IntArray(count)
        val outNormal = IntArray(count)
        val outOrm = IntArray(count)
        val outCoat = IntArray(count)
        val outPreview = IntArray(count)

        val tileSize = tile?.size ?: 1
        val isObi = style.textLayout == BookCoverTextLayout.OBI
        val isTriband = style.frame == BookCoverFrame.TRIBAND
        val isLeatherFrame = style.frame == BookCoverFrame.LEATHER
        val isGlassFrame = style.frame == BookCoverFrame.GLASS
        val isStitched = style.binding == BookCoverBinding.STITCHED
        val isHardcover = style.binding == BookCoverBinding.HARDCOVER

        val keyDir = normalize3(0.32f, -0.36f, 0.88f)
        val fillDir = normalize3(-0.48f, -0.18f, 0.86f)
        val viewDir = floatArrayOf(0f, 0f, 1f)

        for (y in 0 until h) {
            val yf = y.toFloat() / h
            val ty = (y * 2 / 3) % tileSize
            val inObiBand = isObi && yf >= OBI_BAND_TOP_FRAC
            val inTribandPaper = isTriband && yf in TRIBAND_TOP_FRAC..TRIBAND_BOT_FRAC
            val up = max(0, y - 1)
            val dn = if (y + 1 < h) y + 1 else h - 1

            for (x in 0 until w) {
                val xf = x.toFloat() / w
                val tx = (x * 2 / 3) % tileSize
                val idx = y * w + x
                val tIdx = ty * tileSize + tx
                val lt = if (x > 0) x - 1 else 0
                val rt = if (x + 1 < w) x + 1 else w - 1

                val inRibbon = style.showRibbon && isInRibbon(xf, yf, request.compact)
                val baseColor = albedoPx[idx]
                var aR = Color.red(baseColor) / 255f
                var aG = Color.green(baseColor) / 255f
                var aB = Color.blue(baseColor) / 255f

                // Material micro-tone & base PBR channels
                var nx = tile?.nx?.get(tIdx) ?: 0f
                var ny = tile?.ny?.get(tIdx) ?: 0f
                var rough = tile?.roughness?.get(tIdx) ?: params.roughness
                var ao =
                    if (tile != null) {
                        1f - (1f - tile.ao[tIdx]) * params.aoStrength
                    } else {
                        1f
                    }
                var metallic = params.metallic
                var clearcoat = params.clearcoat
                val microTone = tile?.tone?.get(tIdx) ?: 0f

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
                } else if (isLeatherFrame) {
                    rough = (rough * 0.55f + 0.46f * 0.45f).coerceIn(0.32f, 0.62f)
                    clearcoat = max(clearcoat, 0.44f)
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

                // Heightfield slope (title deboss + blind-emboss pattern)
                val dhx = (heightField[y * w + rt] - heightField[y * w + lt]) * 1.65f
                val dhy = (heightField[dn * w + x] - heightField[up * w + x]) * 1.65f
                nx += dhx
                ny += dhy

                // Blind-emboss pattern AO darkening inside recessed lines
                val patAlpha = patPx?.let { ((it[idx] ushr 24) and 0xFF) / 255f } ?: 0f
                if (patAlpha > 0.04f && !inObiBand) {
                    ao *= (1f - patAlpha * 0.28f)
                }

                // Spot-UV title ink: glossy varnish over title without making it metallic
                val titleAlpha = ((titlePx[idx] ushr 24) and 0xFF) / 255f
                if (style.spotUvTitle && titleAlpha > 0.15f && !inObiBand) {
                    rough = rough * (1f - titleAlpha) + SPOT_UV_ROUGHNESS * titleAlpha
                    clearcoat = max(clearcoat, SPOT_UV_CLEARCOAT * titleAlpha)
                }

                // Metallic Gold Foil: ornate border, filigree, leather gilt rule, gold motif & gilt text.
                // Boost partial alpha from hairline gilt strokes so foil stamping remains crisp metallic gold.
                val rawGilt = (((giltPx[idx] ushr 24) and 0xFF) / 255f * 1.65f).coerceIn(0f, 1f)
                val textGilt =
                    if (masks.isGiltTextLayout) {
                        (titleAlpha * 1.35f).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                val giltMask = max(rawGilt, textGilt)
                if (giltMask > 0.12f && !inObiBand && !inRibbon) {
                    rough = rough * (1f - giltMask) + params.foilRoughness * giltMask
                    metallic = max(metallic, params.foilMetallic * giltMask)
                    clearcoat = max(clearcoat, params.foilClearcoat * giltMask)
                    // Keep foil albedo warm and luminous so conductor Fresnel flashes gold.
                    aR = aR * (1f - giltMask) + 0.90f * giltMask
                    aG = aG * (1f - giltMask) + 0.77f * giltMask
                    aB = aB * (1f - giltMask) + 0.50f * giltMask
                }

                val invLen = 1f / sqrt(nx * nx + ny * ny + 1f)
                val nnx = nx * invLen
                val nny = ny * invLen
                val nnz = invLen

                outAlbedo[idx] = rgbByte(aR, aG, aB)
                outNormal[idx] = rgbByte(nnx * 0.5f + 0.5f, nny * 0.5f + 0.5f, nnz * 0.5f + 0.5f)
                outOrm[idx] = rgbByte(ao, rough, metallic)
                outCoat[idx] = rgbByte(clearcoat, clearcoat, clearcoat)
                outPreview[idx] =
                    shadeRestPixel(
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
                        keyDir = keyDir,
                        fillDir = fillDir,
                        viewDir = viewDir,
                    )
            }
        }

        masks.giltMask.recycle()
        masks.titleMask.recycle()
        masks.patternMask?.recycle()

        val albedoOut = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        albedoOut.setPixels(outAlbedo, 0, w, 0, 0, w, h)
        val normalOut = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        normalOut.setPixels(outNormal, 0, w, 0, 0, w, h)
        val ormOut = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        ormOut.setPixels(outOrm, 0, w, 0, 0, w, h)
        val coatOut = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        coatOut.setPixels(outCoat, 0, w, 0, 0, w, h)
        val previewOut = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        previewOut.setPixels(outPreview, 0, w, 0, 0, w, h)
        albedoBmp.recycle()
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
    private fun shadeRestPixel(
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
        keyDir: FloatArray,
        fillDir: FloatArray,
        viewDir: FloatArray,
    ): Int {
        val ar = aR.pow(2.2f)
        val ag = aG.pow(2.2f)
        val ab = aB.pow(2.2f)
        val nDotV = max(nz, 0.001f)
        val f0r = 0.04f * (1f - metallic) + ar * metallic
        val f0g = 0.04f * (1f - metallic) + ag * metallic
        val f0b = 0.04f * (1f - metallic) + ab * metallic

        var lr = ar * (0.28f * (1f - metallic)) * ao
        var lg = ag * (0.28f * (1f - metallic)) * ao
        var lb = ab * (0.28f * (1f - metallic)) * ao

        // Metallic ambient glint so gold foil shimmers softly even at rest
        val envMetal = (0.38f + (1f - roughness) * 0.42f) * metallic
        lr += f0r * envMetal
        lg += f0g * envMetal
        lb += f0b * envMetal

        val keyContrib =
            cookTorranceContribution(
                nx,
                ny,
                nz,
                keyDir[0],
                keyDir[1],
                keyDir[2],
                viewDir[0],
                viewDir[1],
                viewDir[2],
                nDotV,
                ar,
                ag,
                ab,
                f0r,
                f0g,
                f0b,
                roughness,
                metallic,
                clearcoat,
                clearcoatRoughness,
                1.95f,
            )
        val fillContrib =
            cookTorranceContribution(
                nx,
                ny,
                nz,
                fillDir[0],
                fillDir[1],
                fillDir[2],
                viewDir[0],
                viewDir[1],
                viewDir[2],
                nDotV,
                ar,
                ag,
                ab,
                f0r,
                f0g,
                f0b,
                roughness,
                metallic,
                clearcoat,
                clearcoatRoughness,
                0.72f,
            )
        val rim = (1f - nDotV).pow(4f) * sheen * (1f - metallic) * 0.25f
        lr += keyContrib[0] + fillContrib[0] + rim
        lg += keyContrib[1] + fillContrib[1] + rim
        lb += keyContrib[2] + fillContrib[2] + rim

        // Soft Reinhard shoulder tone mapping + linear -> sRGB
        val oR = (lr / (1f + lr * 0.55f)).coerceIn(0f, 1f).pow(1f / 2.2f)
        val oG = (lg / (1f + lg * 0.55f)).coerceIn(0f, 1f).pow(1f / 2.2f)
        val oB = (lb / (1f + lb * 0.55f)).coerceIn(0f, 1f).pow(1f / 2.2f)
        return rgbByte(oR, oG, oB)
    }

    @Suppress("LongParameterList")
    private fun cookTorranceContribution(
        nx: Float,
        ny: Float,
        nz: Float,
        lx: Float,
        ly: Float,
        lz: Float,
        vx: Float,
        vy: Float,
        vz: Float,
        nDotV: Float,
        ar: Float,
        ag: Float,
        ab: Float,
        f0r: Float,
        f0g: Float,
        f0b: Float,
        roughness: Float,
        metallic: Float,
        clearcoat: Float,
        clearcoatRoughness: Float,
        intensity: Float,
    ): FloatArray {
        val nDotL = (nx * lx + ny * ly + nz * lz).coerceAtLeast(0f)
        if (nDotL <= 0f) return floatArrayOf(0f, 0f, 0f)
        val h = normalize3(lx + vx, ly + vy, lz + vz)
        val nDotH = (nx * h[0] + ny * h[1] + nz * h[2]).coerceAtLeast(0f)
        val vDotH = (vx * h[0] + vy * h[1] + vz * h[2]).coerceAtLeast(0f)
        val alpha = max(roughness * roughness, 0.03f)
        val a2 = alpha * alpha
        val denom = nDotH * nDotH * (a2 - 1f) + 1f
        val d = a2 / (PI.toFloat() * denom * denom + 1e-4f)
        val k = ((roughness + 1f) * (roughness + 1f)) / 8f
        val g = (nDotV / (nDotV * (1f - k) + k)) * (nDotL / (nDotL * (1f - k) + k))
        val fresnelTerm = (1f - vDotH).coerceIn(0f, 1f).pow(5f)
        val fr = f0r + (1f - f0r) * fresnelTerm
        val fg = f0g + (1f - f0g) * fresnelTerm
        val fb = f0b + (1f - f0b) * fresnelTerm
        val specDenom = 4f * nDotV * nDotL + 1e-4f
        val s = d * g / specDenom
        val kd = (1f - metallic) * nDotL * INV_PI * intensity
        var cr = (kd * (1f - fr) * ar + fr * s * nDotL * intensity)
        var cg = (kd * (1f - fg) * ag + fg * s * nDotL * intensity)
        var cb = (kd * (1f - fb) * ab + fb * s * nDotL * intensity)
        if (clearcoat > 0.01f) {
            val ca = max(clearcoatRoughness * clearcoatRoughness, 0.025f)
            val ca2 = ca * ca
            val cd = ca2 / (PI.toFloat() * (nDotH * nDotH * (ca2 - 1f) + 1f).pow(2f) + 1e-4f)
            val coatSpec = cd * 0.25f * clearcoat * (0.04f + 0.96f * fresnelTerm) * nDotL * intensity
            cr += coatSpec
            cg += coatSpec
            cb += coatSpec
        }
        return floatArrayOf(cr, cg, cb)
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
