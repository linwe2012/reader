# Sand Garden page turn

## Result and checks

- Departing ink gathers into a school of 20 varied fish. Inspect intermediate frames for recognizable silhouettes, oscillating tails and staggered paths.
- Fish disturb sand and leave ripples as the actual next page appears. Inspect successive frames for moving grains and legible destination text.
- Paper stays stationary. Compare background features across frames.
- Tap and horizontal drag work in both directions, including reversal and cancellation. Check finger-following progress, restored starting page and correct destination.
- Light and dark themes remain readable. Inspect exact endpoints and representative intermediate frames.
- The style appears in reader settings and persists. Select it, reopen settings and check the reader transition.

## Implementation checkpoint

- `SandGardenRenderer.kt` draws a stationary paper surface, moving page bands, 20 deterministic fish, wakes, 420 sand grains and small arriving-ink samples with Android Canvas. Fish bodies project source bitmap patches into their silhouettes. This is a procedural approximation of ink gathering, with no glyph segmentation or AGSL dependency.
- `PageTurnStage.kt` creates and resets the renderer. `PageTurnModels.kt` selects horizontal dragging. `PageTurnController.kt` captures touch origin and keeps the actual departing and destination bitmaps and forward progress for both directions. Tap uses the existing programmatic turn path. The speed setting controls automatic playback and release.
- `ReadingContract.kt` appends the style enum. `ReaderSettingsSheet.kt` exposes it with strings in all five locales. DataStore and backup already serialize enum names. The default remains physical curl.
- `PageSoundSynthesizer.kt` shares the ink-wash sound. No separate page-turn preview exists in reader settings.
- Ripples start at the touch origin. The source-ink transition uses bitmap patches, so inspect the visual result closely on a live device.

## Verification and handoff

- [x] Style, persistence and settings wiring implemented
- [x] Renderer and Canvas rendering path implemented
- [x] Initial focused tests and translation checks passed
- [x] Light and dark exported frame sheets inspected
- [ ] Tap, drag, reverse and cancellation verified on a live phone
- [ ] Live frame timing and visual quality reviewed

The initial `./gradlew :feature:reader:testDebugUnitTest checkTranslations` run passed. See `.dev-executor/responses/fishcheck-1798521226-20004.log`. The test reports showed 27 PageTurnEngineTest, 2 SandGardenControllerTest and 2 SandGardenRendererTest cases, with zero failures or skips. The second pass also passed all 31 cases and translation checks at 00:28:07 EST on December 29, 2026. See `.dev-executor/responses/fishcheck-1798521756-26024.log`. Renderer tests check deterministic reversal and exact endpoints. Both theme sheets were viewed again after the ink movement adjustment. The renderer uses the same Canvas path across Android versions. No live phone verification or separate older Android device test has been completed.

To regenerate visual exports, create `feature/reader/build/sand-garden-preview` from the repository root, then submit `./gradlew :feature:reader:testDebugUnitTest --tests com.linleon.reader.feature.reader.pageturn.SandGardenRendererTest --rerun` through the dev executor. The test writes `sand-garden-light.png`, `sand-garden-dark.png` and 52 light-theme frames under `frames/` when that directory exists. Open both sheets to inspect intermediate states.

For live verification, build with `./gradlew :app:assembleDebug` through the executor, acquire the documented device lease and install the current build. Select Sand Garden in reader settings, inspect both themes, and exercise taps, forward/backward drags and cancellation. Capture and open distinct screenshots during turns and at rest. Record results here.
