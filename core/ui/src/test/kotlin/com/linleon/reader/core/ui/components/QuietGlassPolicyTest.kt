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

        // Frosted capture stays allocated while frozen so bars never flash unblurred during page flips.
        val frostedBar =
            resolveQuietGlassDecision(
                request =
                    QuietGlassConsumerRequest(
                        role = QuietMaterialRole.CHROME_BAR,
                        style = QuietGlassStyleMode.FROSTED,
                        transitionFrozen = true,
                    ),
                capability = liquidCapable,
            )
        assertTrue(frostedBar.freezeSampling)
        assertTrue(frostedBar.needsFrostedCapture)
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
}
