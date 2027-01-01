# Reader Liquid Glass — make the Library look like one material

Implementation brief for the Android app, based on `2022ba1`. This replaces the earlier plan. **Implement Phase 1 as one complete UI change.** If you are assigned only Phase 1, deliver Library, Settings and the shared popover, dialog and sheet treatment. Leave capture consolidation for later. All acceptance checks run on the development host. No connected hardware, ADB, emulator, installation or release is required.

## What the user should see

| Outcome | Check that catches a failure |
|---|---|
| Both bars and the menu share a smoked or pale neutral palette. The menu blocks more background detail than either bar. | Move the same red and white book covers under each surface. Compare interior colors on matching patches and check the red/white boundary across the menu. Fail if one control becomes red, another gray and the third black. |
| The menu is readable across the whole grid. | Check the least legible part of Import book, the formats underneath and icons over red, white and black. Fail if a book edge reads as a divider, a label changes polarity halfway across, or content behind the menu shows a second set of controls. |
| All and the active navigation destination feel selected within their parent. | Switch selections. A subtle moving fill and accent remain. A second independently refracting pill, dark slab or double rim fails. |
| Alerts look nearly solid and sheets become opaque as they expand. | Drag a sheet through half, intermediate and full height, then reverse. Fail any jump, visible book at full height or second dim layer. Compare the same alert over white and black. |
| Settings offers one global preference between Regular and Clear. | Change it once. Both bars and their preview change together. Menus, popovers and modals retain their readability protection. Recreate settings with saved data. Four tuning tabs, independent sliders or unchanged Library output fail. |
| Disabled Liquid Glass incurs no Liquid-specific work. Page turns and 3D book motion retain their existing handoffs. | Check actual resource creation and draw counters by mode. Check snapshot ownership, commit and cancel transitions using focused host tests in Phase 2. |

## Why the last change could look identical

The latest change adjusted the default large-area transparency to 0.64. That gives 0.36 tint before scaling, and previously stored values can win. The menu uses the large-area path. The bars have their own inputs and the selected destination can draw a separate Clear lens. Changing one default leaves most of the screen untouched.

A common backdrop still samples red at one coordinate and white at another. Blurring a large patch of red leaves its center red. Renaming roles or moving capture ownership can therefore preserve every visible pixel. **Change the color applied to the sampled content, the layer order and the selection treatment.** Test them before optimizing capture.

## Phase 1 — ship a visible difference

### 1. Reproduce the failure on the host

Use a fixed 390 × 844 dp, two-column Library scene. Set the first row to solid red and white, the next to white and black. Include a patterned cover beneath the bottom bar. Pin the collection filter over the first row, select Library and open the real overflow menu across the column boundary and the row gap. Include the actual Import book formats. Add a second scroll offset that moves red under the bottom bar. Save the current output and resolved draw inputs before editing. Use synthetic covers only.

Run this scene in light and dark themes, once with defaults and once with deliberately conflicting legacy bar, lens, large-area and popup preferences. Record which branch each surface uses. Force the supported Liquid branch through a test seam when necessary. A fallback-only comparison cannot demonstrate the Liquid change.

### 2. Change the pixels in core UI first

In [QuietGlassSurface.kt](../core/ui/src/main/kotlin/com/linleon/reader/core/ui/components/QuietGlassSurface.kt) introduce one resolved Liquid recipe per theme and variant. In [QuietMaterial.kt](../core/ui/src/main/kotlin/com/linleon/reader/core/ui/components/QuietMaterial.kt) resolve geometry, elevation and interaction along with the presentation rule below. Keep these rules in one resolver. Route the draw calls through that recipe. Replace the legacy per-tier tint, dim, alpha scaling and lens overrides for migrated surfaces. Do not multiply the new recipe by the old values.

#### Presentation rules

Apple recommends [Regular for text-heavy popovers and alerts](https://developer.apple.com/design/human-interface-guidelines/materials) and shows [a partial sheet becoming opaque at full height](https://developer.apple.com/videos/play/wwdc2025/323/?time=402). The numbers below are Reader design targets. Apple does not specify these percentages.

Use one palette, light direction, edge treatment and compositing function. Keep one saved preference. Resolve how much of the background comes through automatically, according to what the user needs to read. Do not add new variants or sliders.

| Presentation | Base recipe | Effective transmission t | Visible result |
|---|---|---:|---|
| Library filter and bottom navigation | User preference | 18% Regular, 32% Clear | Colored light from books is visible behind both bars. |
| Overflow menu or anchored popover | Regular even when Clear is selected | 8% | Only a hint of cover color remains beneath the menu. The cover split disappears as a recognizable shape. |
| Alert or confirmation dialog | Regular | 4% | The panel reads as almost solid. Keep one existing modal scrim behind it. |
| Partial modal sheet | Regular | 8% falling to 0% | The underlying scene is visible around the inset sheet. Its interior settles to opaque as it grows. |
| Full-height sheet or full-screen task | Opaque theme surface | 0% | No cover, paper or reader text bleeds through. No backdrop capture for this panel. |

For a sheet, map its actual height between the partial and full anchors to p in [0, 1]. Use `t = 0.08 × (1 − p² × (3 − 2p))`. Drive this with the current drag position so reversing retraces the same curve. Fade the optical rim with the same factor. At full height paint the same opaque neutral N reached by the curve. If there is only a full-height anchor, start opaque. Keep sheet content and buttons fully legible throughout. Treat a modal scrim separately from panel transmission.

#### Base recipes

Use the following values in core UI. The table above supplies the final t before compositing. Never multiply the two transmission values together.

| Property | Regular, default | Clear |
|---|---:|---:|
| Backdrop transmission t | 0.18 | 0.32 |
| Retained saturation s | 0.32 | 0.42 |
| Interior blur radius | 22 dp | 14 dp |
| Neutral anchor N, dark / light | #20242A / #F5F5F7 | same |
| Inner highlight, top edge fading downward | 1 dp at 12% white | same |
| Optical edge | 4 dp maximum, zero dispersion | same |

Draw in this order.

1. Sample the clean content under the shape. Keep the existing refraction at the perimeter only. Blur the sample once. Preserve a continuous soft field across cover boundaries. Exclude sibling controls, text and selection fills from this source.
2. **Normalize the backdrop alone.** For an opaque blurred sample B, use this transform in normalized sRGB components. Y here is a mixing weight. Use linearized luminance separately for contrast checks.

       Y = dot(B, [0.2126, 0.7152, 0.0722])
       muted = Y + s * (B - Y)
       interior = (1 - t) * N + t * muted

   Implement as one color matrix on the sampled layer, or equivalent saturation followed by a neutral source-over fill of opacity `1 - t`. Preserve alpha and clip to the component. If the effect library provides no filter hook, isolate its backdrop draw in the component and apply the matrix there. Avoid a full-screen copy. Disable any baked-in duplicate tint or dim. Keep refraction away from the text area.
3. Add one restrained rim. Give the menu a soft exterior shadow for elevation. Leave the bars visible and stable when it opens. Keep anchored menus free of global dimming and extra dark plates. Preserve the single dim layer for blocking modals.
4. Draw selection, icons and text last at full intended opacity. Use stable light ink on dark glass and dark ink on light glass. Keep the ink choice consistent across each surface. Do not let per-sample adaptive color callbacks flip it while scrolling. Use the existing accessible fallback if contrast cannot be met.

**Bar checkpoints.** In the flat interior of a dark Regular surface, pure red should become `#302429`, white `#484B50` and black `#1A1E22`. Dark Clear should give `#422327` over red and `#676A6E` over white. Light Regular should give `#DED0D1` over red and `#F7F7F8` over white. These are reference outputs of the formula before edges, labels and selection. A red pill, an opaque uniform slab and an unchanged passthrough each fail different samples.

### 3. Wire the actual Library surfaces

| Production entry point | Required edit |
|---|---|
| [LibraryScreen.kt](../feature/library/src/main/kotlin/com/linleon/reader/feature/library/LibraryScreen.kt), collection filter near 795 | Replace the direct glass call with the semantic chrome surface. Keep collapse behavior and tap targets. Remove any additional colored glass behind All and + Collection. |
| Same file, popup invocation near 1013 and [QuietPopupMenu.kt](../core/ui/src/main/kotlin/com/linleon/reader/core/ui/components/QuietPopupMenu.kt) | Resolve `FLOATING_MENU` as a Regular popover with t = 0.08 before it can fall through to the generic large-area branch. Remove the independent large-area/popup optics from this route. Preserve positioning, focus, insets and dismissal. For a separate window use a matching neutral fallback when a valid local source is unavailable. Never sample a different window's coordinates. |
| Shared `QuietModalDialog` and `QuietModalSheet` entry points in core UI | Resolve dialog or sheet explicitly at the presentation boundary. Pass sheet expansion to the backdrop draw only. Preserve dismissal, focus, insets and existing reader HUD suppression. For windows without a valid backdrop use opaque N and skip the effect. Do not stack window blur and an in-app blur. |
| Library bottom bar near 3335 and selected destination near 3408–3465 | Use the same chrome surface. Replace the nested Clear lens with a clipped foreground fill, starting at 10% light ink in dark mode and 7% dark ink in light mode. Use this treatment for All as well. Keep the animated position, icon accent and existing navigation snapshot. |
| [MainActivity.kt](../app/src/main/java/com/linleon/reader/MainActivity.kt), theme and settings providers | Propagate the single resolved choice to the real app, popup host and preview. Include theme and variant in memoization keys. Leave unrelated control placement and the book stage alone. |

Keep the current backdrop owners where valid. If a capture includes a sibling bar, move its source boundary below chrome. Do not defer the visible work until the roots share one texture.

### 4. Replace the four-panel editor in the same change

Edit [OverlayGlassSettingsScreen.kt](../feature/library/src/main/kotlin/com/linleon/reader/feature/library/OverlayGlassSettingsScreen.kt). Replace the tab strip and its bodies beginning around line 411. Remove their state, per-role reset actions and independent preview calculations. Keep the current style availability rules.

    Overlay style     Solid     Frosted     Liquid Glass
    Glass             Regular   Clear

    ┌──────────────────────────────────────┐
    │ All    + Collection              ••• │
    │ Red cover     ┌────────────────────┐ │
    │               │ Sort books         │ │
    │ White cover   │ Import book        │ │
    │               └────────────────────┘ │
    │ Library   Collections   Sources   …  │
    └──────────────────────────────────────┘
                         Light    Dark

Show the two-option row only for Liquid Glass. The preview uses the same three production components with a fixed backdrop. Selecting Clear makes both bars clearer while the open menu stays subdued. Light/Dark changes the preview only. Retain front-page navigation visibility, floating pill layout, shortcuts and localization. Keep the four old tabs and optical sliders out of the UI, including advanced sections.

Add a single persisted `LiquidGlassVariant` with `REGULAR` and `CLEAR` in [ReaderSettings.kt](../core/model/src/main/kotlin/com/linleon/reader/model/ReaderSettings.kt). Wire its update through the existing settings flow, [DataStore](../core/database/src/main/kotlin/com/linleon/reader/core/database/repository/DataStoreReaderSettingsRepository.kt) and [backup/restore](../core/database/src/main/kotlin/com/linleon/reader/core/database/backup/RoomAppDataBackupManager.kt). Missing or unknown values resolve to Regular. Keep old keys for rollback but ignore their optics in the new path. Never clear preferences or change the selected overlay mode. Check fresh data, upgrade, restart and backup round-trip.

### 5. Prove Phase 1 on the host

Use [SandGardenRendererTest.kt](../feature/reader/src/test/kotlin/com/linleon/reader/feature/reader/pageturn/SandGardenRendererTest.kt) as the existing Robolectric native graphics example. Add focused host test dependencies only where missing. Use a Compose host fixture with the production controls and a deterministic bitmap in place of live backdrop capture. Replace only the unavailable sampling/refraction input. Exercise the production color matrix, layering and selections. Render the actual Settings composable and exercise its selector through Compose semantics. An independently painted mock or a test that only returns a variant name cannot pass.

- Save before, Regular and Clear PNGs under the module build directory. Open the matched results together. Check both themes and the same menu-open position. Show the whole screen and a crop across the boundary. The collection bar and bottom bar should stay in the same color family as the popup.
- For flat patches away from edges, compare the production transform to the numeric checkpoints within two 8-bit levels per channel. On identical uniform backdrops the two bar interiors must agree within three levels. Switching variants must change both bars even with conflicting old preferences.
- Render the real popup, alert and sheet components over uniform black and white inputs. Measure the change per RGB channel inside the panel, away from text, shadow and rim, using inputs after any scrim. Expect 20 ± 2 levels for a popover, 10 ± 2 for a dialog, and 20, 10, 0 at sheet progress 0, 0.5, 1. Full height must be independent of the backdrop. Repeat in Clear. Fail if the popup or dialog inherits the bars’ increased transmission. Check the opaque separate-window fallback independently.
- Inspect a scan line through a blank part of the menu over the red/white join. Fail a hard one-pixel step greater than 8 levels per channel. Check normal text, including secondary formats, at 4.5:1 and functional icons at 3:1 against their local backgrounds. Adjust the shared recipe or foreground when a check fails. Keep the underlying book pixels outside chrome and shadow unchanged.
- Assert that the visible selector contains exactly Regular and Clear, the obsolete tabs and sliders are absent, and switching modes removes the selector. Verify preview and Library read the saved value. Run [the material schema check](../scripts/check-material-schema.sh) for the edited routes.
- Report the changed call sites, PNG paths, sampled values and settings cases. Distinguish host compositing evidence from live GPU refraction. Do not claim hardware performance or exact shader fidelity from these checks.

## Phase 2 — isolate cost and protect book motion

Keep these changes separate from the visual patch. Use the project's focused host tests and development executor. No performance capture is a prerequisite.

1. **Decide before allocating.** Resolve effective style, developer gating, high contrast, power and low-memory fallbacks, API support and TTS overrides before creating a backdrop. Split the combined state so Solid allocates no blur or Liquid resources and Frosted can use its own blur alone. Gate capture modifiers, observers, frame callbacks, lens resources and window effects. Count real factory, record and draw calls in host tests for cold start and Liquid → Solid → Frosted → Liquid. Require zero Liquid-specific calls while disabled and disposal on exit. Check TTS AUTO independently.
2. **Protect page turns.** Keep [ReaderScreen.kt](../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/ReaderScreen.kt) controls outside the page capture. Keep AndroidView compatibility fallbacks. Never apply the glass transform to paper or book content. Retain the pinned final frame until the live target commits. Extend [PageTurnEngineTest](../feature/reader/src/test/kotlin/com/linleon/reader/feature/reader/pageturn/PageTurnEngineTest.kt) or the relevant view test to check committed, cancelled and interrupted turns. Assert unchanged page ownership, no overlay in the source and no blank handoff frame.
3. **Protect 3D transitions.** Leave [BookOpenStage.kt](../app/src/main/java/com/linleon/reader/BookOpenStage.kt) camera, PBR, timing, spine placement and live reader parent unchanged. Reuse the frozen navigation image. Prevent recursive capture of the animation and restore live chrome only after handoff. Extend [BookStageControllerTest](../app/src/test/java/com/linleon/reader/BookStageControllerTest.kt) where ownership changes. Check open, close, predictive-back cancellation and interruption for duplicate or missing chrome and remounts.
4. **Consolidate only compatible sources.** Share a clean capture only for consumers with the same root, coordinates and lifetime. Compare captured area and allocation counts on the host. Drop consolidation if it expands the work or changes Phase 1 output. Keep the common visual recipe regardless.

## Handoff

Deliver the Library, Settings, popover, dialog and sheet changes together first. Include evidence from the old-preference case and state which rendering branch ran. A change limited to defaults, a new role model, a shared capture, a preview-only control or a shader that no production surface uses leaves Phase 1 open.
