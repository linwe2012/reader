package com.linleon.reader.core.ui.components

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class QuietGlassPolicyTest {
    private val liquidCapable =
        QuietGlassCapability(
            apiLevel = 34,
            allowBackdropEffects = true,
            allowLiveBlur = true,
            allowLiveRefraction = true,
            reduceMotion = false,
            highContrast = false,
            powerSaveMode = false,
        )

    @Before
    fun setUp() {
        QuietGlassDiagnostics.enabled = true
        QuietGlassDiagnostics.reset()
    }

    @After
    fun tearDown() {
        QuietGlassDiagnostics.enabled = true
        QuietGlassDiagnostics.reset()
    }

    @Test
    fun solidModeRequestsZeroBackdropAndZeroLiquidWork() {
        val decision =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.CHROME_BAR,
                        style = QuietGlassStyleMode.SOLID,
                        interactiveLens = true,
                    ),
                capability = liquidCapable,
            )
        assertEquals(QuietGlassEffectivePath.SOLID, decision.effectivePath)
        assertFalse(decision.needsVitroCapture)
        assertFalse(decision.needsFrostedCapture)
        assertFalse(decision.needsWindowBlur)
        assertFalse(decision.allowActiveLens)
        assertFalse(decision.allowAdaptiveTint)
        assertFalse(decision.freezeSampling)
    }

    @Test
    fun hiddenConsumerAndCardContentNeverRequestBackdropWork() {
        val hiddenDecision =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.CHROME_BAR,
                        style = QuietGlassStyleMode.LIQUID,
                        visible = false,
                        interactiveLens = true,
                    ),
                capability = liquidCapable,
            )
        val cardDecision =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.CARD_CONTENT,
                        style = QuietGlassStyleMode.LIQUID,
                        visible = true,
                    ),
                capability = liquidCapable,
            )
        assertEquals(QuietGlassEffectivePath.SOLID, hiddenDecision.effectivePath)
        assertFalse(hiddenDecision.needsVitroCapture)
        assertEquals(QuietGlassEffectivePath.SOLID, cardDecision.effectivePath)
        assertFalse(cardDecision.needsVitroCapture)
    }

    @Test
    fun frostedModeRequestsOnlyFrostedCaptureAndZeroLiquidFeatures() {
        val decision =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.CHROME_BAR,
                        style = QuietGlassStyleMode.FROSTED,
                        interactiveLens = true,
                    ),
                capability = liquidCapable,
            )
        assertEquals(QuietGlassEffectivePath.FROSTED_LAYER, decision.effectivePath)
        assertTrue(decision.needsFrostedCapture)
        assertFalse(decision.needsVitroCapture)
        assertFalse(decision.allowActiveLens)
        assertFalse(decision.allowAdaptiveTint)
    }

    @Test
    fun liquidModeEnablesVitroAndLocksMenuPolarity() {
        val barDecision =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.CHROME_BAR,
                        style = QuietGlassStyleMode.LIQUID,
                        interactiveLens = true,
                    ),
                capability = liquidCapable,
            )
        assertEquals(QuietGlassEffectivePath.VITRO_LIQUID, barDecision.effectivePath)
        assertTrue(barDecision.needsVitroCapture)
        assertFalse(barDecision.needsFrostedCapture)
        assertTrue(barDecision.allowActiveLens)
        assertTrue(barDecision.allowAdaptiveTint)

        val menuDecision =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.FLOATING_MENU,
                        style = QuietGlassStyleMode.LIQUID,
                        hostKind = QuietGlassHostKind.SAME_WINDOW_OVERLAY,
                    ),
                capability = liquidCapable,
            )
        assertEquals(QuietGlassEffectivePath.VITRO_LIQUID, menuDecision.effectivePath)
        assertTrue(menuDecision.needsVitroCapture)
        assertFalse(menuDecision.allowAdaptiveTint)
    }

    @Test
    fun reduceMotionHighContrastPowerSaverAndApiFallbackAreHonored() {
        val reducedMotion =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.CHROME_BAR,
                        style = QuietGlassStyleMode.LIQUID,
                        interactiveLens = true,
                    ),
                capability = liquidCapable.copy(reduceMotion = true),
            )
        assertEquals(QuietGlassEffectivePath.VITRO_LIQUID, reducedMotion.effectivePath)
        assertFalse(reducedMotion.allowActiveLens)
        assertFalse(reducedMotion.allowAdaptiveTint)

        val highContrast =
            resolveQuietGlassDecision(
                request = QuietGlassConsumerRequest(role = QuietMaterialRole.CHROME_BAR, style = QuietGlassStyleMode.LIQUID),
                capability = liquidCapable.copy(highContrast = true),
            )
        assertEquals(QuietGlassEffectivePath.SOLID, highContrast.effectivePath)
        assertFalse(highContrast.needsVitroCapture)

        val powerSave =
            resolveQuietGlassDecision(
                request = QuietGlassConsumerRequest(role = QuietMaterialRole.CHROME_BAR, style = QuietGlassStyleMode.LIQUID),
                capability = liquidCapable.copy(powerSaveMode = true),
            )
        assertEquals(QuietGlassEffectivePath.SOLID, powerSave.effectivePath)

        val api31Fallback =
            resolveQuietGlassDecision(
                request = QuietGlassConsumerRequest(role = QuietMaterialRole.CHROME_BAR, style = QuietGlassStyleMode.LIQUID),
                capability = liquidCapable.copy(apiLevel = 31, allowLiveRefraction = false),
            )
        assertEquals(QuietGlassEffectivePath.FROSTED_LAYER, api31Fallback.effectivePath)
        assertTrue(api31Fallback.needsFrostedCapture)
        assertFalse(api31Fallback.needsVitroCapture)
    }

    @Test
    fun androidViewAndDialogWindowHostsFollowStrictRouting() {
        val androidView =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.CHROME_BAR,
                        style = QuietGlassStyleMode.LIQUID,
                        hostKind = QuietGlassHostKind.ANDROID_VIEW_SURFACE,
                    ),
                capability = liquidCapable,
            )
        assertEquals(QuietGlassEffectivePath.SOLID, androidView.effectivePath)
        assertFalse(androidView.needsVitroCapture)
        assertFalse(androidView.needsFrostedCapture)

        val dialogApi31 =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.MODAL_DIALOG,
                        style = QuietGlassStyleMode.LIQUID,
                        hostKind = QuietGlassHostKind.DIALOG_WINDOW,
                    ),
                capability = liquidCapable.copy(apiLevel = 31),
            )
        assertEquals(QuietGlassEffectivePath.WINDOW_BLUR, dialogApi31.effectivePath)
        assertTrue(dialogApi31.needsWindowBlur)
        assertFalse(dialogApi31.needsVitroCapture)

        val dialogApi30 =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.MODAL_DIALOG,
                        style = QuietGlassStyleMode.LIQUID,
                        hostKind = QuietGlassHostKind.DIALOG_WINDOW,
                    ),
                capability = liquidCapable.copy(apiLevel = 30, allowLiveBlur = false, allowLiveRefraction = false),
            )
        assertEquals(QuietGlassEffectivePath.SOLID, dialogApi30.effectivePath)
        assertFalse(dialogApi30.needsWindowBlur)
    }

    @Test
    fun transitionFreezeSuppressesSceneDemandSampling() {
        val activeBar =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.CHROME_BAR,
                        style = QuietGlassStyleMode.LIQUID,
                        interactiveLens = true,
                        transitionFrozen = true,
                    ),
                capability = liquidCapable,
            )
        assertTrue(activeBar.freezeSampling)
        assertFalse(activeBar.needsVitroCapture)
        assertFalse(activeBar.allowActiveLens)
        assertFalse(activeBar.allowAdaptiveTint)

        val combined = combineQuietGlassDemand(listOf(activeBar))
        assertTrue(combined.transitionFrozen)
        assertFalse(combined.needsVitroCapture)
        assertFalse(combined.needsFrostedCapture)
        assertFalse(combined.hasActiveLens)
    }

    @Test
    fun geometrySmoothstepAndRimBoundsKeepLargeSurfaceCentersQuiet() {
        val smallPill =
            computeQuietGlassGeometry(
                shortSideDp = 48f,
                cornerRadiusDp = 24f,
                requestedRefractionHeightDp = 12f,
                requestedRefractionAmountDp = 24f,
            )
        val midpoint =
            computeQuietGlassGeometry(
                shortSideDp = 148f,
                cornerRadiusDp = 22f,
                requestedRefractionHeightDp = 12f,
                requestedRefractionAmountDp = 24f,
            )
        val largeMenu =
            computeQuietGlassGeometry(
                shortSideDp = 260f,
                cornerRadiusDp = 22f,
                requestedRefractionHeightDp = 24f,
                requestedRefractionAmountDp = 36f,
            )
        assertEquals(0f, smallPill.sizeFactor, 0.0001f)
        assertEquals(0.5f, midpoint.sizeFactor, 0.0001f)
        assertEquals(1f, largeMenu.sizeFactor, 0.0001f)
        // Rim height on large menu is bounded by corner radius * 0.72 (~15.84dp)
        assertTrue(largeMenu.refractionHeightDp <= 22f * 0.72f + 0.01f)
        // Center stays quiet: edge band fraction is small on large menus
        assertTrue(largeMenu.edgeBandFraction < 0.15f)
        // Small pills keep a proportionally tighter cap relative to shortSide
        assertTrue(smallPill.refractionHeightDp <= 48f * 0.28f + 0.01f)
    }

    @Test
    fun lazyBackdropStatesAllocateZeroResourcesAndDiagnosticsTrackCounts() {
        val backdrop = QuietGlassBackdropState()
        val lensBackdrop = QuietGlassLensBackdropState()
        assertNull(backdrop.layer)
        assertNull(backdrop.vitroBackdrop)
        assertFalse(backdrop.isCapturingVitro)
        assertFalse(backdrop.isCapturingFrosted)
        assertNull(lensBackdrop.vitroBackdrop)
        assertFalse(lensBackdrop.isCapturing)

        val initial = QuietGlassDiagnostics.snapshot()
        assertEquals(0, initial.vitroBackdropAllocations)
        assertEquals(0, initial.frostedLayerAllocations)
        assertEquals(0, initial.vitroCaptureRecords)
        assertEquals(0, initial.frostedCaptureRecords)
        assertEquals(0, initial.lensPasses)
        assertEquals(0, initial.adaptiveSamples)
        assertEquals(0, initial.windowBlurRequests)

        QuietGlassDiagnostics.recordVitroBackdropAllocation()
        QuietGlassDiagnostics.recordFrostedLayerAllocation()
        QuietGlassDiagnostics.recordVitroCaptureRecord()
        QuietGlassDiagnostics.recordFrostedCaptureRecord()
        QuietGlassDiagnostics.recordLensPass()
        QuietGlassDiagnostics.recordAdaptiveSample()
        QuietGlassDiagnostics.recordWindowBlurRequest()

        val after = QuietGlassDiagnostics.snapshot()
        assertEquals(1, after.vitroBackdropAllocations)
        assertEquals(1, after.frostedLayerAllocations)
        assertEquals(1, after.vitroCaptureRecords)
        assertEquals(1, after.frostedCaptureRecords)
        assertEquals(1, after.lensPasses)
        assertEquals(1, after.adaptiveSamples)
        assertEquals(1, after.windowBlurRequests)

        QuietGlassDiagnostics.reset()
        assertEquals(0, QuietGlassDiagnostics.vitroBackdropAllocations)
    }

    @Test
    fun liquidGlassRecipeNormalizationMatchesPhase1Checkpoints() {
        fun assertColorNear(
            expectedHex: Long,
            actual: androidx.compose.ui.graphics.Color,
            maxDelta: Int = 2,
        ) {
            val er = ((expectedHex shr 16) and 0xFF).toInt()
            val eg = ((expectedHex shr 8) and 0xFF).toInt()
            val eb = (expectedHex and 0xFF).toInt()
            val ar = kotlin.math.round(actual.red * 255f).toInt()
            val ag = kotlin.math.round(actual.green * 255f).toInt()
            val ab = kotlin.math.round(actual.blue * 255f).toInt()
            assertTrue("R expected=$er actual=$ar", kotlin.math.abs(er - ar) <= maxDelta)
            assertTrue("G expected=$eg actual=$ag", kotlin.math.abs(eg - ag) <= maxDelta)
            assertTrue("B expected=$eb actual=$ab", kotlin.math.abs(eb - ab) <= maxDelta)
        }

        val darkRegular = resolveQuietLiquidGlassRecipe(com.linleon.reader.model.LiquidGlassVariant.REGULAR, isDark = true)
        assertColorNear(
            0x302429,
            normalizeQuietLiquidGlassBackdrop(
                androidx.compose.ui.graphics
                    .Color(0xFFFF0000),
                darkRegular,
            ),
        )
        assertColorNear(
            0x484B50,
            normalizeQuietLiquidGlassBackdrop(
                androidx.compose.ui.graphics
                    .Color(0xFFFFFFFF),
                darkRegular,
            ),
        )
        assertColorNear(
            0x1A1E22,
            normalizeQuietLiquidGlassBackdrop(
                androidx.compose.ui.graphics
                    .Color(0xFF000000),
                darkRegular,
            ),
        )

        val darkClear = resolveQuietLiquidGlassRecipe(com.linleon.reader.model.LiquidGlassVariant.CLEAR, isDark = true)
        assertColorNear(
            0x422327,
            normalizeQuietLiquidGlassBackdrop(
                androidx.compose.ui.graphics
                    .Color(0xFFFF0000),
                darkClear,
            ),
        )
        assertColorNear(
            0x676A6E,
            normalizeQuietLiquidGlassBackdrop(
                androidx.compose.ui.graphics
                    .Color(0xFFFFFFFF),
                darkClear,
            ),
        )

        val lightRegular = resolveQuietLiquidGlassRecipe(com.linleon.reader.model.LiquidGlassVariant.REGULAR, isDark = false)
        assertColorNear(
            0xDED0D1,
            normalizeQuietLiquidGlassBackdrop(
                androidx.compose.ui.graphics
                    .Color(0xFFFF0000),
                lightRegular,
            ),
        )
        assertColorNear(
            0xF7F7F8,
            normalizeQuietLiquidGlassBackdrop(
                androidx.compose.ui.graphics
                    .Color(0xFFFFFFFF),
                lightRegular,
            ),
        )
    }

    @Test
    fun phase2StyleTransitionsAndResolveStyleModeEnforceZeroAllocationGating() {
        assertEquals(QuietGlassStyleMode.SOLID, resolveQuietGlassStyleMode(glassEnabled = false, liquidGlass = false))
        assertEquals(QuietGlassStyleMode.SOLID, resolveQuietGlassStyleMode(glassEnabled = false, liquidGlass = true))
        assertEquals(QuietGlassStyleMode.FROSTED, resolveQuietGlassStyleMode(glassEnabled = true, liquidGlass = false))
        assertEquals(QuietGlassStyleMode.LIQUID, resolveQuietGlassStyleMode(glassEnabled = true, liquidGlass = true))

        // Phase 2 transition sequence: LIQUID -> SOLID -> FROSTED -> LIQUID
        val liquid =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.CHROME_BAR,
                        style = QuietGlassStyleMode.LIQUID,
                        interactiveLens = true,
                    ),
                capability = liquidCapable,
            )
        assertEquals(QuietGlassEffectivePath.VITRO_LIQUID, liquid.effectivePath)
        assertTrue(liquid.needsVitroCapture)
        assertTrue(liquid.allowActiveLens)
        assertTrue(liquid.allowAdaptiveTint)

        val solid =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.CHROME_BAR,
                        style = QuietGlassStyleMode.SOLID,
                        interactiveLens = true,
                    ),
                capability = liquidCapable,
            )
        assertEquals(QuietGlassEffectivePath.SOLID, solid.effectivePath)
        assertFalse(solid.needsVitroCapture)
        assertFalse(solid.needsFrostedCapture)
        assertFalse(solid.allowActiveLens)
        assertFalse(solid.allowAdaptiveTint)

        val frosted =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.CHROME_BAR,
                        style = QuietGlassStyleMode.FROSTED,
                        interactiveLens = true,
                    ),
                capability = liquidCapable,
            )
        assertEquals(QuietGlassEffectivePath.FROSTED_LAYER, frosted.effectivePath)
        assertFalse(frosted.needsVitroCapture)
        assertTrue(frosted.needsFrostedCapture)
        assertFalse(frosted.allowActiveLens)
        assertFalse(frosted.allowAdaptiveTint)

        val backToLiquid =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.CHROME_BAR,
                        style = QuietGlassStyleMode.LIQUID,
                        interactiveLens = true,
                    ),
                capability = liquidCapable,
            )
        assertEquals(liquid, backToLiquid)
    }
}
