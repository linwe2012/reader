# Book cover materials

The offline study compares three generated cover finishes under the same light and tilt. It is a visual reference for future Android work. Finish assignment, per-book colors, preferences and Android implementation remain outside this study.

## Run the study

From the Reader root, with Node.js installed, build the self-contained page.

```sh
node docs/book-materials/build-demo.mjs /tmp/bookcloth.html
```

Choose an output path outside the Reader repository. Open the output in a browser. No server or network is needed. Edit `demo/index.template.html`, `demo/study.css` and `demo/study.js`, then rebuild. Compare at the default angles, with Book tilt at 0°, and while moving Light angle or using Animate light. Reset restores the starting values.

## Reference and provenance

The first finish uses [Book Pattern by Rob Tuytel](https://polyhaven.com/a/book_pattern), distributed by Poly Haven under [CC0](https://polyhaven.com/license). The checked-in source maps in `assets/book-pattern/` are `color-1.jpg`, `color-2.jpg`, `normal-gl.jpg`, `roughness.jpg` and `ambient-occlusion.jpg`. The other two finishes are procedural. Retain provenance with derived assets.

## Source map

- [Page template](demo/index.template.html) defines the three books and controls.
- [Styles](demo/study.css) define geometry, type and responsive layout.
- [Study code](demo/study.js) generates the textures and calculates lighting.
- [Builder](build-demo.mjs) embeds the [source maps](assets/book-pattern/) in the offline page.

## Reproduce the surfaces

The demo renders 360 × 540 face canvases and 640 × 112 detail strips. All three share base RGB (53, 69, 82), geometry, type and lighting. For reusable maps, keep the normal and tone fields independent of color. Supply the base RGB from the caller at the final shading step and resolve text ink separately.

### 1. Book cloth

Read the maps at 1024 × 1024. Wrap coordinates modulo 1024. Sample at `(2*x, 2*y)` for faces and `(x, y)` for strips. Luminance uses weights .2126, .7152 and .0722.

```text
nx = (normal.r / 127.5 - 1) * .85
ny = (normal.g / 127.5 - 1) * .85
neighbors = (L(color1, x-4, y) + L(color1, x+4, y)
           + L(color1, x, y-4) + L(color1, x, y+4)) / 4
tone = clamp((L(color1) + L(color2)) / 2 - neighbors, -.16, .16) * 72
tone += clamp(L(AO) - .7, -.3, .3) * 3
```

Coordinates in this pseudocode refer to the sampled map location. The high pass suppresses broad wear and folds. Roughness is sampled into material data and is currently unused by the shading calculation.

### 2. Bindery weave

```text
a = x * 2π / 3.4
b = y * 2π / 3.4
over = 1 if (floor(x / 3.4) + floor(y / 3.4)) % 2 else -1
nx = cos(a) * (.14 + .045 * over)
ny = cos(b) * (.14 - .045 * over)
tone = (sin(a) + sin(b)) * .65 + (random() - .5) * .9
```

The seeded generator keeps the texture stable.

### 3. Matte board

Use independent seeded noise for `nx` and `ny` in ±.0225 and tone in ±1.1. Keep relief shallow and the highlight broad. Avoid creases and large-scale noise.

### Shared lighting

```text
z = 1 / sqrt(1 + nx² + ny²)
lx = sin(a-t) * .85; ly = -.34; lz = cos(a-t) * .85
hx = sin(a*.5-t) * .9; hz = cos(a*.5-t) * .9
diffuse = (nx*lx + ny*ly + lz) * z
field = (x/width - .5) * .36
spec = max(0, (nx*(hx+field) - ny*.13 + hz)*z)^p
broad = max(0, hz + field*hx)^12
shade = (diffuse-lz)*43 + spec*15 + broad*14
val = tone + shade
edge = 1 - .035 * ((x/width-.5)*2)^2
RGB = clamp((baseRGB + val * [1.12, 1, .85]) * edge, 0, 255)
```

Here `a` is the light angle and `t` the tilt, both in radians. Use `p=20` for cloth and weave. For board use `p=12`, and replace shade factors 43 and 15 with 17 and 8.

## Compose the book

Back to front, draw the back board, a narrow striped page block, then the front board with the shaded surface. Place a contrasting binding strip over the left 12% and a fine hinge at 13%. The binding uses a horizontal gradient with stops at 0%, 25%, 60%, 78%, 90% and 100%. Add a restrained edge highlight and shadow, then crisp text above the material. The format sits near the top at 6%, with a small sans-serif face. The title sits near 43%, in a semibold Georgia/serif face. Both begin at 20% of the face width. The demo tilts the whole rigid book about Y and slightly about X and casts a soft external shadow.

Keep the board flat. Thread relief changes lighting at a fine scale, with no broad undulations, folds, warping or paper fibers. Preserve the spine and hinge silhouette at rest. During a turn, transform the same assembled cover and page block around the hinge so texture and type travel together. Keep text sharp and clip it to the board. Preserve real cover art and PDF pages without adding generated typography or cloth.

## Android integration notes

Current generated covers live in `feature/library/src/main/kotlin/com/linleon/reader/feature/library/ClothBookCover.kt` (`ClothboundGeneratedCover`, `LinenTextureCache`). `LibraryScreen.kt` routes through `BookCoverThumbnail`, resolves the theme's cover palette and preserves imported art and PDFs. `BookshelfSpineView.kt` handles shelf spines and placement. `app/src/main/java/com/linleon/reader/BookOpenStage.kt` uses the thumbnail in the transition. Keep feature dependencies within the boundaries in `AGENTS.md`.

For production, precompute small tileable textures or normal data off the UI thread and cache by material and scale. Use theme-resolved base and ink colors. Keep shader objects and paints out of per-frame allocation paths. Set texture scale in density-aware units so a thumbnail and a lifted cover have consistent thread size. Avoid sampling a full scan on every frame. A static prelit tile or a restrained gradient fallback can support devices without a suitable shader path. The demo's CSS perspective and per-pixel CPU renderer are illustrative and do not reproduce Android rendering exactly.

Check a generated cover at thumbnail and full sizes in light and dark themes. Check the original artwork and PDF paths separately. Compare front-on and tilted views for fine weave without broad wrinkles. During open and close, check that the title, hinge and texture stay attached to the board and that the shelf handoff has no flash. Measure scrolling and transition frame time on a representative device before adopting a per-frame lighting implementation.
