package com.linleon.reader.feature.library

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.FolderPlus
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Settings
import com.linleon.reader.core.ui.components.LocalQuietGlassConfig
import com.linleon.reader.core.ui.components.LocalQuietGlassContentColor
import com.linleon.reader.core.ui.components.LocalQuietGlassEnabled
import com.linleon.reader.core.ui.components.LocalQuietGlassLiquid
import com.linleon.reader.core.ui.components.LocalQuietGlassRuntimePolicy
import com.linleon.reader.core.ui.components.LocalQuietGlassTestBackdropBitmap
import com.linleon.reader.core.ui.components.LocalQuietPopupOverlay
import com.linleon.reader.core.ui.components.QuietGlassRuntimePolicy
import com.linleon.reader.core.ui.components.QuietGlassStyleConfig
import com.linleon.reader.core.ui.components.QuietGlassSurface
import com.linleon.reader.core.ui.components.QuietPopupMenu
import com.linleon.reader.core.ui.components.QuietPopupMenuItem
import com.linleon.reader.core.ui.components.QuietPopupOverlayHost
import com.linleon.reader.core.ui.components.QuietPopupOverlayState
import com.linleon.reader.core.ui.components.resolveQuietLiquidGlassRecipe
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.LiquidGlassVariant
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.model.TtsPlayerGlassStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-mdpi")
class LibraryLiquidGlassHostTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val outputDir = File("build/liquid-glass-verify").apply { mkdirs() }

    private fun conflictingLegacyConfig(variant: LiquidGlassVariant): QuietGlassStyleConfig =
        QuietGlassStyleConfig(
            liquidVariant = variant,
            liquidBlurRadiusDp = 0f,
            liquidDimLevel = 0.85f,
            liquidTransparency = 0.95f,
            liquidRefractionHeightDp = 30f,
            liquidRefraction = 1f,
            liquidDispersion = 1f,
            liquidHighlight = 1.5f,
            liquidPopupBlurRadiusDp = 0f,
            liquidPopupTintStrength = 0.95f,
            liquidPopupDimLevel = 0.80f,
            tintColor = Color(0xFF00FF00),
            popupTintColor = Color(0xFFFF00FF),
        )

    private fun createSplitBackdrop(
        leftArgb: Int = 0xFFFF0000.toInt(),
        rightArgb: Int = 0xFFFFFFFF.toInt(),
        width: Int = 390,
        height: Int = 844,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint()
        paint.color = leftArgb
        canvas.drawRect(0f, 0f, width / 2f, height.toFloat(), paint)
        paint.color = rightArgb
        canvas.drawRect(width / 2f, 0f, width.toFloat(), height.toFloat(), paint)
        return bmp
    }

    private fun createUniformBackdrop(
        argb: Int,
        width: Int = 390,
        height: Int = 844,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(argb)
        return bmp
    }

    @Composable
    private fun SyntheticLibraryGlassScene(
        isDark: Boolean,
        variant: LiquidGlassVariant,
        backdropBitmap: Bitmap,
        showPopupMenu: Boolean = true,
    ) {
        val chrome =
            remember(isDark) {
                if (isDark) {
                    QuietReaderPalettes.deriveChrome(
                        bg = Color(0xFF14161A),
                        ink = Color(0xFFECEAE6),
                        accent = Color(0xFFD4A373),
                    )
                } else {
                    QuietReaderPalettes.deriveChrome(
                        bg = Color(0xFFF6F6F3),
                        ink = Color(0xFF1A1816),
                        accent = Color(0xFF8B5E34),
                    )
                }
            }
        val overlayState = remember { QuietPopupOverlayState() }
        val policy =
            remember {
                QuietGlassRuntimePolicy(
                    reduceMotion = true,
                    isPowerSave = false,
                    isLowRam = false,
                    highContrast = false,
                    supportsBlur = true,
                    supportsShaderRefraction = true,
                )
            }
        val recipe = remember(variant, isDark) { resolveQuietLiquidGlassRecipe(variant, isDark) }
        val config = remember(variant) { conflictingLegacyConfig(variant) }

        MaterialTheme(colorScheme = if (isDark) darkColorScheme() else lightColorScheme()) {
            CompositionLocalProvider(
                LocalQuietGlassEnabled provides true,
                LocalQuietGlassLiquid provides true,
                LocalQuietGlassConfig provides config,
                LocalQuietGlassRuntimePolicy provides policy,
                LocalQuietGlassTestBackdropBitmap provides backdropBitmap,
                LocalQuietPopupOverlay provides overlayState,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(390.dp, 844.dp)
                            .testTag("scene_root"),
                ) {
                    Image(
                        bitmap = backdropBitmap.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize(),
                    )

                    // Top collection strip pill spanning the red/white join (x: 12..276, y: 24..68)
                    QuietGlassSurface(
                        chrome = chrome,
                        shape = CircleShape,
                        color = chrome.surface,
                        contentColor = chrome.ink,
                        shadowElevation = 0.dp,
                        useThemeAppearance = true,
                        modifier =
                            Modifier
                                .align(Alignment.TopStart)
                                .padding(start = 12.dp, top = 24.dp)
                                .size(width = 264.dp, height = 44.dp)
                                .testTag("collection_pill"),
                    ) {
                        val ink = LocalQuietGlassContentColor.current ?: chrome.ink
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .clip(CircleShape)
                                        .background(recipe.selectionFillColor)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(text = "All", color = ink, style = MaterialTheme.typography.labelLarge)
                            }
                            Text(text = "Fiction", color = ink.copy(alpha = 0.78f), style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    // Top right action pill (x: 286..382, y: 24..68) + anchored overflow menu
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(end = 8.dp, top = 24.dp)
                                .size(width = 96.dp, height = 44.dp),
                    ) {
                        QuietGlassSurface(
                            chrome = chrome,
                            shape = CircleShape,
                            color = chrome.surface,
                            contentColor = chrome.ink,
                            shadowElevation = 0.dp,
                            useThemeAppearance = true,
                            modifier = Modifier.fillMaxSize().testTag("action_pill"),
                        ) {
                            val ink = LocalQuietGlassContentColor.current ?: chrome.ink
                            Row(
                                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Lucide.Search, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
                                Icon(Lucide.EllipsisVertical, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
                            }
                        }
                        QuietPopupMenu(
                            expanded = showPopupMenu,
                            onDismissRequest = {},
                            chrome = chrome,
                            minWidth = 236.dp,
                            maxWidth = 260.dp,
                        ) {
                            QuietPopupMenuItem(text = "Sort books", icon = Lucide.ArrowUpDown, chrome = chrome, onClick = {})
                            QuietPopupMenuItem(text = "New collection", icon = Lucide.FolderPlus, chrome = chrome, onClick = {})
                            QuietPopupMenuItem(text = "Settings", icon = Lucide.Settings, chrome = chrome, onClick = {})
                        }
                    }

                    // Bottom floating Library navigation bar
                    LibraryBottomBar(
                        enabledItems = setOf("collections", "sources", "settings"),
                        activeKey = "library",
                        floatingPill = true,
                        onLibrary = {},
                        onCollections = {},
                        onSources = {},
                        onSettings = {},
                        applyNavigationBarsPadding = false,
                        chrome = chrome,
                        modifier = Modifier.align(Alignment.BottomCenter).testTag("bottom_bar"),
                    )

                    // In-window popup host rendering QuietPopupMenu through the same Liquid Glass pipeline
                    QuietPopupOverlayHost(state = overlayState)
                }
            }
        }
    }

    private fun savePng(
        bitmap: Bitmap,
        name: String,
    ): File {
        val file = File(outputDir, name)
        file.outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return file
    }

    private fun rgbHex(pixel: Int): String = String.format("#%06X", pixel and 0xFFFFFF)

    private fun assertRgbNear(
        label: String,
        expectedHex: Int,
        actualPixel: Int,
        maxDelta: Int = 2,
    ) {
        val er = (expectedHex shr 16) and 0xFF
        val eg = (expectedHex shr 8) and 0xFF
        val eb = expectedHex and 0xFF
        val ar = (actualPixel shr 16) and 0xFF
        val ag = (actualPixel shr 8) and 0xFF
        val ab = actualPixel and 0xFF
        val d = max(abs(er - ar), max(abs(eg - ag), abs(eb - ab)))
        assertTrue(
            "$label expected=${String.format("#%06X", expectedHex)} actual=${rgbHex(actualPixel)} maxChannelDelta=$d (limit $maxDelta)",
            d <= maxDelta,
        )
    }

    private fun relativeLuminance(argb: Int): Double {
        fun lin(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = lin((argb shr 16) and 0xFF)
        val g = lin((argb shr 8) and 0xFF)
        val b = lin(argb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun contrastRatio(
        fgArgb: Int,
        bgArgb: Int,
    ): Double {
        val l1 = relativeLuminance(fgArgb)
        val l2 = relativeLuminance(bgArgb)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun assertSmoothHorizontalJoin(
        label: String,
        bmp: Bitmap,
        y: Int,
        startX: Int,
        endX: Int,
        maxStep: Int = 8,
    ) {
        var worstStep = 0
        var prev = bmp.getPixel(startX, y)
        for (x in (startX + 1)..endX) {
            val cur = bmp.getPixel(x, y)
            val dr = abs(((cur shr 16) and 0xFF) - ((prev shr 16) and 0xFF))
            val dg = abs(((cur shr 8) and 0xFF) - ((prev shr 8) and 0xFF))
            val db = abs((cur and 0xFF) - (prev and 0xFF))
            worstStep = max(worstStep, max(dr, max(dg, db)))
            prev = cur
        }
        assertTrue("$label max 1px join step=$worstStep exceeded limit=$maxStep", worstStep <= maxStep)
    }

    @Test
    fun darkRegular_splitRedWhite_matchesCheckpointsAndSmoothJoin() {
        val backdrop = createSplitBackdrop()
        composeRule.setContent {
            SyntheticLibraryGlassScene(isDark = true, variant = LiquidGlassVariant.REGULAR, backdropBitmap = backdrop)
        }
        composeRule.waitForIdle()
        val captured = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val saved = savePng(captured, "library-dark-regular-split.png")

        // Collection pill vertical center (y=46 avoids text, 1dp top highlight, and bottom rim; x=140 over red, x=255 over white)
        val redSample = captured.getPixel(140, 46)
        val whiteSample = captured.getPixel(255, 46)
        // Right action pill over white (x=334, y=46)
        val actionWhiteSample = captured.getPixel(334, 46)
        // Overflow popup interior over white (x=355, y=130)
        val popupWhiteSample = captured.getPixel(355, 130)
        println(
            "DARK_REGULAR_SPLIT saved=${saved.absolutePath} " +
                "red=${rgbHex(redSample)} white=${rgbHex(whiteSample)} " +
                "actionWhite=${rgbHex(actionWhiteSample)} popupWhite=${rgbHex(popupWhiteSample)}",
        )

        assertRgbNear("Dark Regular red", 0x302429, redSample)
        assertRgbNear("Dark Regular white", 0x484B50, whiteSample)
        assertRgbNear("Dark Regular action white", 0x484B50, actionWhiteSample)
        assertRgbNear("Dark Regular popup white", 0x484B50, popupWhiteSample)
        assertSmoothHorizontalJoin("Dark Regular collection join", captured, y = 46, startX = 165, endX = 225)

        val darkInk = 0xFFF6F3EE.toInt()
        assertTrue("Contrast over red >= 4.5", contrastRatio(darkInk, redSample) >= 4.5)
        assertTrue("Contrast over white >= 4.5", contrastRatio(darkInk, whiteSample) >= 4.5)
    }

    @Test
    fun darkRegular_uniformBlack_matchesCheckpointAndAllThreeSurfacesAgree() {
        val backdrop = createUniformBackdrop(0xFF000000.toInt())
        composeRule.setContent {
            SyntheticLibraryGlassScene(isDark = true, variant = LiquidGlassVariant.REGULAR, backdropBitmap = backdrop)
        }
        composeRule.waitForIdle()
        val captured = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val saved = savePng(captured, "library-dark-regular-black.png")

        val collectionSample = captured.getPixel(150, 46)
        val popupSample = captured.getPixel(355, 130)
        val bottomBarSample = captured.getPixel(195, 806)
        println(
            "DARK_REGULAR_BLACK saved=${saved.absolutePath} " +
                "collection=${rgbHex(collectionSample)} popup=${rgbHex(popupSample)} bottomBar=${rgbHex(bottomBarSample)}",
        )

        assertRgbNear("Dark Regular black (collection)", 0x1A1E22, collectionSample)
        assertRgbNear("Dark Regular black (popup)", 0x1A1E22, popupSample)
        assertRgbNear("Dark Regular black (bottomBar)", 0x1A1E22, bottomBarSample)
        assertRgbNear("Collection vs Popup agreement", collectionSample and 0xFFFFFF, popupSample, maxDelta = 3)
        assertRgbNear("Collection vs BottomBar agreement", collectionSample and 0xFFFFFF, bottomBarSample, maxDelta = 3)
    }

    @Test
    fun darkClear_splitRedWhite_matchesCheckpointsAndSmoothJoin() {
        val backdrop = createSplitBackdrop()
        composeRule.setContent {
            SyntheticLibraryGlassScene(isDark = true, variant = LiquidGlassVariant.CLEAR, backdropBitmap = backdrop)
        }
        composeRule.waitForIdle()
        val captured = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val saved = savePng(captured, "library-dark-clear-split.png")

        val redSample = captured.getPixel(140, 46)
        val whiteSample = captured.getPixel(255, 46)
        println("DARK_CLEAR_SPLIT saved=${saved.absolutePath} red=${rgbHex(redSample)} white=${rgbHex(whiteSample)}")

        assertRgbNear("Dark Clear red", 0x422327, redSample)
        assertRgbNear("Dark Clear white", 0x676A6E, whiteSample)
        assertSmoothHorizontalJoin("Dark Clear collection join", captured, y = 46, startX = 165, endX = 225)

        val darkInk = 0xFFF6F3EE.toInt()
        assertTrue("Dark Clear contrast over red >= 4.5", contrastRatio(darkInk, redSample) >= 4.5)
        assertTrue("Dark Clear contrast over white >= 4.5", contrastRatio(darkInk, whiteSample) >= 4.5)
    }

    @Test
    fun lightRegular_splitRedWhite_matchesCheckpointsAndSmoothJoin() {
        val backdrop = createSplitBackdrop()
        composeRule.setContent {
            SyntheticLibraryGlassScene(isDark = false, variant = LiquidGlassVariant.REGULAR, backdropBitmap = backdrop)
        }
        composeRule.waitForIdle()
        val captured = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val saved = savePng(captured, "library-light-regular-split.png")

        val redSample = captured.getPixel(140, 46)
        val whiteSample = captured.getPixel(255, 46)
        println("LIGHT_REGULAR_SPLIT saved=${saved.absolutePath} red=${rgbHex(redSample)} white=${rgbHex(whiteSample)}")

        assertRgbNear("Light Regular red", 0xDED0D1, redSample)
        assertRgbNear("Light Regular white", 0xF7F7F8, whiteSample)
        assertSmoothHorizontalJoin("Light Regular collection join", captured, y = 46, startX = 165, endX = 225)

        val lightInk = 0xFF181614.toInt()
        assertTrue("Light Regular contrast over red >= 4.5", contrastRatio(lightInk, redSample) >= 4.5)
        assertTrue("Light Regular contrast over white >= 4.5", contrastRatio(lightInk, whiteSample) >= 4.5)
    }

    @Test
    fun overlayGlassSettings_liquidShowsTwoVariantSelector_andHidesWhenNonLiquid() {
        var latestSettings by mutableStateOf(
            ReaderSettings(
                developerOptionsEnabled = true,
                readerOverlayGlassStyle = TtsPlayerGlassStyle.LIQUID_GLASS,
                liquidGlassVariant = LiquidGlassVariant.REGULAR,
                overlayLiquidBlurRadiusDp = 12f,
            ),
        )
        val hostPolicy =
            QuietGlassRuntimePolicy(
                reduceMotion = true,
                isPowerSave = false,
                isLowRam = false,
                highContrast = false,
                supportsBlur = false,
                supportsShaderRefraction = false,
            )
        composeRule.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalQuietGlassRuntimePolicy provides hostPolicy) {
                    OverlayGlassSettingsScreen(
                        settings = latestSettings,
                        onUpdateSettings = { transform -> latestSettings = transform(latestSettings) },
                        onBack = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Liquid Glass style").assertIsDisplayed()
        composeRule.onNodeWithText("Regular").assertIsDisplayed()
        composeRule.onNodeWithText("Clear").assertIsDisplayed()

        // 4-tab optical editor tabs and sliders are displayed alongside the 2-variant selector
        composeRule.onNodeWithText("Regular glass").assertIsDisplayed()
        composeRule.onNodeWithText("Active lens").assertIsDisplayed()
        composeRule.onNodeWithText("Large area").assertIsDisplayed()
        composeRule.onNodeWithText("Modals").assertIsDisplayed()
        composeRule.onNodeWithText("Blur radius").assertExists()
        composeRule.onNodeWithText("Bezel width").assertExists()

        // Selecting Clear updates only liquidGlassVariant while preserving legacy prefs and overlay style
        composeRule.onNodeWithText("Clear").performClick()
        composeRule.waitForIdle()
        assertEquals(LiquidGlassVariant.CLEAR, latestSettings.liquidGlassVariant)
        assertEquals(TtsPlayerGlassStyle.LIQUID_GLASS, latestSettings.readerOverlayGlassStyle)
        assertEquals(12f, latestSettings.overlayLiquidBlurRadiusDp, 0.001f)

        // Switching to Frosted hides the Liquid Glass style selector
        composeRule.onNodeWithText("Frosted").performClick()
        composeRule.waitForIdle()
        assertEquals(TtsPlayerGlassStyle.FROSTED, latestSettings.readerOverlayGlassStyle)
        composeRule.onNodeWithText("Liquid Glass style").assertDoesNotExist()
        composeRule.onNodeWithText("Regular glass").assertDoesNotExist()
    }
}
