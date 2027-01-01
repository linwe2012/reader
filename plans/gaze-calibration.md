# Reader · Gaze calibration that adapts to reading position

Implementation handoff · 31 December 2026 · Reader revision `e67cbd41f32a` · Android gaze beta

**Goal.** Calibrate once in a comfortable reading position, add other positions when useful, and let Reader reuse the closest reliable calibration. Keep manual selection available. Never make a reader move toward and away from the camera during standard setup.

**First release.** Ship reliable single-profile calibration and persistence behind the existing beta gate. Add multiple profiles and manual locking next. Enable automatic matching only after it beats a single calibration on the same reading sessions. Leave interpolation experimental.

## What the reader should experience

| Outcome | Check that catches a failure |
|---|---|
| The target is easy to find and follow | Calibrate with the phone at a normal reading distance. A target must stay still during capture, remain clear of controls and pause progress during a blink. |
| Distance is captured without a movement exercise | Complete one calibration without changing posture. A missing distance estimate must still allow a usable manual profile. |
| Saved profiles survive closing Reader | Save Sitting and Lying down. Rotate, force-stop and reopen. Both entries, their names and the selection policy must survive. The camera must stay off until gaze control is enabled. |
| Automatic selection is stable | Change from sitting to reclining, then hold steady. Observe at most one committed change. Read across the page, blink and glance away. None of those actions alone should switch profiles. |
| An uncertain match cannot scroll the book accidentally | Present an uncalibrated angle or obscure one eye. The output should pause when confidence is inadequate, with the reading position unchanged. |
| Manual choice takes priority | Lock Sitting, recline and resume the app. No other profile may replace it. A lock never overrides tracking safety checks. |
| The change improves real reading | Compare missed triggers, unintended scrolls, vertical error, responsiveness and capture cost against the current beta. A prettier calibration screen alone does not pass. |

## Starting point and ownership

The links below are relative to this plan in the Reader repository. All file names refer to the reviewed revision. Recheck the revision before implementation.

- [GazeTrackerEngine.kt](../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/gaze/GazeTrackerEngine.kt) owns front CameraX capture and MediaPipe inference. The current target is 480 × 360 with a 100 ms throttle. Iris height and pitch are fused into one signal using fixed weights. The facial transform is requested, but the calibration layer cannot recover the full pose from the fused signal.
- [GazeScrollModels.kt](../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/gaze/GazeScrollModels.kt) contains the one-dimensional fit and scroll state machine. The current fit accepts at least 12 samples and R² ≥ 0.55. Smoothing uses a fixed 0.28 per frame. Retain the current estimator as a comparison during development.
- [GazeScrollOverlays.kt](../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/gaze/GazeScrollOverlays.kt) owns a 12 dp center inside a 36 dp halo. After a 450 ms settle, it travels from 14% to 86% and back in 4.2 seconds. The displayed target position can run ahead of a delayed camera sample.
- [ReaderScreen.kt](../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/ReaderScreen.kt) holds configuration and calibration in Compose memory. It owns the camera lifecycle and scroll gate. The state machine's 20-second sleep request currently lacks a consumer. [ReaderViewModel.kt](../feature/reader/src/main/kotlin/com/linleon/reader/feature/reader/ReaderViewModel.kt) should expose durable preferences and orchestrate profile actions. Keep frame-rate data outside whole-screen UI state.
- [ReaderSettings.kt](../core/model/src/main/kotlin/com/linleon/reader/model/ReaderSettings.kt) and [DataStoreReaderSettingsRepository.kt](../core/database/src/main/kotlin/com/linleon/reader/core/database/repository/DataStoreReaderSettingsRepository.kt) provide the project pattern for persisted preferences. Keep Android APIs out of core model contracts.
- [RoomAppDataBackupManager.kt](../core/database/src/main/kotlin/com/linleon/reader/core/database/backup/RoomAppDataBackupManager.kt) handles explicit backups. Device-specific gaze data should stay out of that export.

## Phase 0 · Establish the baseline and safe lifecycle

1. Start from a clean snapshot of the current behavior. Preserve the existing gaze modes, trigger zone, dwell time, visualizer and touch scrolling. Expose separate development switches for the new calibration flow, profile matcher and optional performance tuning.
2. Record aggregate sample cadence, age at use, eye-valid fraction, calibration duration, scroll starts and stops, and time to stop after loss. Use monotonic timestamps. Keep diagnostic capture opt-in and transient. Never log frames, landmarks, profile names, book text or per-person pose histories.
3. Separate the states Off, Preparing, Calibrating, Validating, Tracking, Paused and Sleeping. Only Tracking may issue a nonzero command. Invalidate the current session generation on disposal so late analyzer callbacks cannot restart scrolling.
4. Honor the existing sleep request by stopping capture and unregistering sensors. Provide an explicit Resume action because an inactive camera cannot see a returning face. Release resources on backgrounding, leaving the book, permission revocation and shutdown. Never start the camera merely because a profile exists.
5. Use a synthetic document with numbered lines and targets at known viewport fractions. Benchmark sitting, reclining and a phone stand when available. Record device, rotation, font scale, light conditions and build. Reserve a second session for validation.

**Gate.** Existing manual reading still works with the feature disabled, permission denied or model missing. With tracking active, losing valid eyes immediately stops scrolling. After the sleep interval there are no camera or sensor callbacks. Resuming creates exactly one analyzer.

## Phase 1 · Collect reliable pose and distance features

Keep two separate signals. The gaze estimator answers where the eyes are directed. The profile matcher answers how the phone is held relative to the face. Reading a different line must not select a new profile.

| Feature group | Use | Failure handling |
|---|---|---|
| Per-eye iris position relative to lids and corners, eye openness, eye agreement | Vertical gaze and sample quality | Reject tiny apertures, outliers and inconsistent eye pairs. Use one eye only when independently validated. |
| Pitch, yaw, roll and normalized face center | Relative pose | Decode the transformation matrix with a documented axis convention. Treat missing transforms as unavailable, never as a measured zero angle. |
| Relative iris diameter and inter-eye separation in a consistent crop | Nearer/farther matching | Reject foreshortened, partially hidden or implausible measurements. Retain a valid-fields mask. |
| Normalized phone gravity vector and display rotation | Distinguish phone tilt, including reclined reading | Prefer Android gravity, fall back to low-pass acceleration while stationary. Ignore unstable or absent sensor data. |
| Capture time, inference completion time and session generation | Alignment and stale-frame rejection | Drop duplicate, stale and out-of-order samples. Map camera and sensor timestamps into the same monotonic time base. |

Document rotation, crop, mirroring, aspect ratio and coordinate units in one transform shared by calibration and tracking. Remap gravity into display coordinates. Test all four rotations with a known symmetric face and a deliberate left/right offset. Avoid applying the front-camera mirror twice.

**Distance policy.** Start with relative scale. Use a robust median of valid eye measurements and normalized face geometry. Record the typical value and its spread while the user holds the phone naturally. For corresponding crops, a larger apparent iris generally indicates a closer eye. Avoid showing precise centimeters until validated. If reliable camera intrinsics are available, an experimental estimate is focal length in pixels × assumed iris diameter ÷ measured iris diameter in matching pixels. Account for crop and resizing. Check against several known distances on the target phone before surfacing it. Reusing a named profile never requires a metric estimate.

**Gate.** At a fixed posture, reading from top to bottom does not cause a profile-scale change large enough to switch. At two controlled distances, the relative estimate orders the distances correctly. Repeat with glasses, low light, head tilt and missing gravity data. Reject bad inputs without NaNs or false certainty.

## Phase 2 · Replace the moving ball with stationary targets

**Interaction.** Use one clear prompt, “Hold your phone as you normally read.” Show an 18 dp solid center with a fine crosshair, a 64 dp high-contrast ring and progress around the outside. Keep the center stationary during collection. Offer a larger ring if needed. Use Reader theme tokens in light and dark mode. Keep Cancel visible. Announce step progress to accessibility services without announcing individual frames.

**Sequence.** Start at center, then upper center, lower center, upper left and lower right. Initial normalized target coordinates in the usable reading viewport are (0.50, 0.50), (0.50, 0.15), (0.50, 0.85), (0.25, 0.32), (0.75, 0.68). Clamp against safe insets, controls and ring radius. Fit the actual displayed coordinates after clamping. Use two separate validation points at (0.70, 0.25) and (0.30, 0.75). Neither validation point contributes to fitting.

1. Acquire a stable face. Animate between targets for about 150 ms, then ignore at least 250 ms after they stop. Do not collect during transitions.
2. Accept at least five unique high-quality captures over at least 400 ms per point. Associate samples with the stationary interval by capture time. Pause the ring during a blink. If pose drifts significantly, discard the affected point and retry it.
3. Aim for 6–8 seconds under good conditions at the existing 10 Hz ceiling. Allow longer when frames are dropped. After two failed attempts offer Retry or Cancel without destroying a previous valid profile.
4. Reduce each target to one robust sample using medians and within-point dispersion. Weight points by stability. Do not let one long dwell dominate the fit.
5. Start with a robust vertical affine fit on a quality-weighted, normalized eye signal. Compare with the existing fused signal. Require adequate spread, the expected slope direction and plausible gain. Do not fit many independent head coefficients to five stationary targets. Only introduce personalized head compensation after collecting genuinely varied poses and validating them separately.
6. Validate in screen-height units. Proposed first gate: median absolute vertical error at most 8% and neither held-out target worse than 15%. Also verify top and bottom targets land on the correct side of the user's active scroll thresholds. Return an actionable result such as “Try again with more light” only if supported by the signal.

**Gate.** A delayed frame from the last target, a blink and an unstable head movement cannot advance the wrong ring. Flat, inverted and poorly separated signals fail cleanly. Validation failure or cancellation leaves the old profile untouched. No scroll occurs during calibration or validation.

## Phase 3 · Persist profiles and add manual selection

Add a small, versioned profile repository interface and immutable types under `:core:model`. Implement a single app-scoped DataStore in `:core:database` using a dedicated device-local file in `noBackupFilesDir`. Bind it in `:app`. Keep profile selection and the selected ID in that same store so updates are atomic. Regular gaze preferences such as trigger zone can follow the existing Reader settings pattern. Do not persist the camera-on state.

| Stored field | Purpose |
|---|---|
| Stable ID, user label, creation/update time | Rename without breaking references. Suggested names include Sitting, Standing, Lying down and Stand. |
| Schema, estimator and feature versions, camera/lens identity, crop and rotation convention | Reject incompatible calibration models after an upgrade or camera change. |
| Gaze coefficients, valid signal range, baseline quality statistics | Estimate vertical position and detect extrapolation. |
| Pose medians, robust per-feature spread, availability mask and relative scale | Match a future session without retaining raw observations. |
| Held-out errors and sample quality summary | Show measured calibration quality separately from current posture similarity. |
| Policy and optional locked profile ID | Restore Auto or Locked. The live candidate and dwell timers are transient. |

**Privacy and migration.** Store no photos, camera frames, raw landmarks, iris texture, face embeddings or biometric identity templates. A profile describes a reading setup. It cannot authenticate a person. Keep it on the device and out of the Reader backup/export format, sync and logs. The current in-memory calibration has no durable records to migrate. On corrupt or unsupported data, disable that profile and offer recalibration. Preserve other valid entries and all library data.

**Settings flow.** Put one Profiles section inside current gaze settings. Show the active profile, Automatic matching, and Add position. Selecting an entry locks it. Each entry offers Rename, Recalibrate and Delete. A new profile becomes available only after passing validation. Replace a profile transactionally and retain its ID. Deleting the active profile pauses scrolling, clears any lock and requires a fresh match or manual selection. A one-profile user can start reading immediately after successful calibration.

Localize all new strings in English, Simplified Chinese, Japanese, French and Spanish. Use at least 48 dp touch targets and check large text. Keep the live diagnostic visualizer behind the existing developer setting.

**Gate.** Create three profiles, lock the second, restart the process, rename it, cancel a recalibration, then delete it. Verify the saved ID, selection state and zero scroll while unresolved. Export and restore a backup. No profile record or device-specific identifier should transfer. Previously saved books, reading locations and reader settings remain intact.

## Phase 4 · Automatic matching without unwanted scrolling

Run the matcher in observation-only mode first. Log aggregate selection counts against a manually chosen reference during controlled sessions. Enable automatic application behind a separate switch only after validation.

### Candidate ranking

1. Reject incompatible camera, coordinate-system and model versions. Screen rotation changes should pause output and re-evaluate compatibility. Never reuse untransformed axes.
2. Take a rolling median of roughly 0.8 seconds of valid pose samples. Use angular differences for pitch, yaw and roll, angular distance between gravity vectors, normalized face-center displacement and a log scale ratio for relative distance.
3. Normalize each difference by a robust spread with a nonzero floor. A single still calibration can underestimate natural within-profile variation, so choose floors from repeated sessions. Clip individual contributions to avoid one noisy feature dominating.
4. Compute the weighted root mean square of the normalized differences. Initial group weights are 40% head pose, 25% relative scale, 20% gravity and 15% face position. Renormalize available groups and require enough evidence to distinguish candidates. As a starting rule, require reliable head pose and at least one other independent group.
5. A lower score is a better match. Use both an absolute acceptance threshold and a margin over the runner-up. Tune these from labeled sessions, including unregistered positions. Similarity is not a probability. Two labels with indistinguishable measurements should stay ambiguous.

### Switching contract

| Situation | Action |
|---|---|
| Starting in Auto | Pause until a candidate is compatible, clearly separated and stable. |
| Current profile remains a good match | Keep it. Do not switch for a small advantage. |
| A different profile scores at least 20% better for two continuous seconds and passes the absolute gate | Stop scroll output, commit the new ID once, clear stale smoothing and dwell state, then reacquire valid gaze. |
| Ambiguous match | Retain the current profile only while it remains within its own safe range. Otherwise pause and offer Choose profile or Calibrate. |
| Blink, sudden motion or stale samples | Stop output immediately. Do not count missing time toward a pending switch. Reacquire before rearming. |
| Locked profile | Bypass ranking. Still reject invalid samples, incompatible geometry and excessive drift. |
| Touch interaction or open settings | Give direct user input priority. Suspend automated scrolling until the gesture or overlay ends. |

Use a brief candidate cooldown after a switch, initially three seconds. Never interpolate scroll velocities from two profiles. Reset pending dwell triggers and require a fresh neutral or rearm condition before a new scroll can begin. Avoid a visible jump by leaving the book at its current position during reacquisition. Make matching deterministic on a recorded sequence of synthetic features.

**Gate.** A scripted Sitting → Lying down → Sitting transition yields exactly two switches. Alternating two near-equal scores for 30 seconds yields none. No stale dwell event may fire after a switch. A low-confidence, unfamiliar posture must pause instead of forcing whichever candidate ranks first.

## Phase 5 · Improve responsiveness and qualify on the K70

Avoid changing calibration, frame rate and smoothing in the same experiment. First compare the new fit with the old one at the current cadence. Next compare manual and automatic profiles with the same fit. Finally vary filtering and camera throughput.

- Replace the fixed per-frame smoothing coefficient with a timestamp-aware filter. Compare a time-based exponential baseline with a One Euro filter. Reset on long gaps. Measure stationary jitter and time to respond to a deliberate glance separately.
- Measure 10, 15, 20 and, if supported, 30 analyzed frames per second. Record actual cadence and capture-to-result latency. A higher camera request alone is insufficient. Retain latest-frame backpressure. Evaluate bitmap reuse, rotation costs and adaptive idle sampling before increasing resolution.
- Compare 480 × 360 with one higher supported resolution only if landmark quality is the measured limitation. Use the lowest sustainable setting that meets the accuracy target. Observe power and thermal behavior over a 15-minute continuous reading session.
- Exercise every existing scroll mode. Check bottom-zone activation, dwell cancellation, upward glance, early blink, head tilt, short camera interruptions and the return from sleep. Keep configured dwell time separate from estimator latency.

### Proposed release criteria

These numbers are starting targets for evaluation, not measured results. Freeze the criteria before the device comparison. Record raw counts beside percentages and report per-position results so a good sitting result cannot conceal failures while reclining.

| Measure | Initial acceptance target |
|---|---|
| Standard calibration | Median ≤ 8 s in good light, with successful completion in at least 9 of 10 attempts |
| Vertical gaze error | Median ≤ 8% of reading height and p90 ≤ 15% across independent evaluation points |
| Profile matching | At least 18 correct selections in 20 known-position returns. Report pauses separately. No forced match in 10 deliberately unmatched cases. |
| Stability | Zero unintended switches in a 10-minute steady reading session per position. No movement caused solely by switching. |
| Scroll intent | At least 18 of 20 deliberate triggers recognized. No more than one unintended start per 10 minutes, and no regression versus baseline. |
| Responsiveness | After a deliberate gaze step, report median and p95 time to enter the intended zone before configured dwell. Require improvement without worse stationary jitter. |
| Cost | No continuously queued frames, camera activity after exit or new sustained thermal throttling. Compare power and dropped frames against the prior build. |

Use a physical Redmi K70 for the first measurements, then another available Android device before broad rollout. Include bright and dim rooms, glasses if applicable, side-lying and upright reading, similar near/far setups, and a device without a usable gravity sensor. Measure against the user's best manually selected model as well as the original single calibration. Test quality on fresh sessions, never only on training targets.

**Go/no-go.** Enable Auto by default only when it improves over a single profile across changing positions and approaches manual selection without additional unwanted movement. If it fails, retain the saved manual profiles and collect the failure cases. A regression in automatic matching must not force a rollback of target size or persistence.

## Phase 6 · Optional interpolation and extended calibration

Only after the previous gates pass, try estimating a continuous model between two validated setups. Require the same camera, compatible axes, similar pose and a measured distance between the two calibrated distances. Blend predicted gaze coordinates with bounded weights. Do not blend incompatible coefficients, switch labels continuously or extrapolate beyond calibration. Compare held-out intermediate distances against the nearest single profile and disable blending when it increases error.

Offer an optional “Add another distance” flow if a user frequently reads closer or farther away. Ask them to choose a second comfortable distance and remain still during collection. Do not make them follow the target while moving their head. Keep a single-position path available.

## Verification and handoff

| Focused check | Coverage |
|---|---|
| Extend [GazeScrollStateMachineTest.kt](../feature/reader/src/test/kotlin/com/linleon/reader/feature/reader/gaze/GazeScrollStateMachineTest.kt) | Blink, stale frame, switch while armed, no reactivation until neutral, sleep and manual takeover. |
| New calibration and matcher unit tests in `:feature:reader` | Timestamp pairing, target clamping, outlier rejection, incomplete data, score ties, orientation and switching. Use a fake monotonic clock. |
| Profile repository tests in `:core:database` | Atomic create/replace/delete, duplicate labels, corrupted records, incompatible versions and process restart. |
| Extend [RoomAppDataBackupManagerTest.kt](../core/database/src/test/kotlin/com/linleon/reader/core/database/backup/RoomAppDataBackupManagerTest.kt) | Export exclusion and restore safety. |
| Focused Compose checks and translation validation | Stationary ring, capture pause, retry, lock, unknown posture, font scaling, both themes and all five locales. |
| Physical-device comparison | Record the measures above, exact revision, device, settings and any gaps. Use synthetic reading passages. Keep diagnostic data local. |

Use the repository's [agent guide](../AGENTS.md) and dev executor for future implementation checks. Deliver each phase as an independently reviewable change with its gate results. Maintain separate switches for the new fit, automatic selection and interpolation. Rollback turns off the affected behavior without deleting profiles or modifying user books.

**First task for the implementing agent.** Trace one sample from capture to scroll command, connect the camera sleep request and implement the stationary-target coordinator using a fake clock. Keep automatic profile selection off. Demonstrate that a delayed frame cannot be collected under the next target before beginning the profile matcher.

## Technical references

- [Google's iris depth-estimation method](https://research.google/blog/mediapipe-iris-real-time-iris-tracking-depth-estimation/) explains the relationship between apparent iris size, camera geometry and approximate distance. Its published results do not establish Reader accuracy.
- [Android motion sensors](https://developer.android.com/develop/sensors-and-location/sensors/sensors_motion) and [sensor coordinate systems](https://developer.android.com/develop/sensors-and-location/sensors/sensors_overview) inform the gravity fallback and display-axis mapping.
- [Fixation target research by Thaler et al.](https://pubmed.ncbi.nlm.nih.gov/23099046/) motivates the ring and crosshair. The proposed dp sizes still need an in-app comparison.
- [Android Auto Backup exclusions](https://developer.android.com/identity/data/autobackup) describe the device-local storage option. Reader's explicit backup path needs its own check.
- [One Euro filter](https://gery.casiez.net/1euro/) describes the adaptive smoothing approach and tuning procedure.
