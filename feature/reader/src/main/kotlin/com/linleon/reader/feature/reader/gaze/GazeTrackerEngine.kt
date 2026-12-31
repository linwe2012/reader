package com.linleon.reader.feature.reader.gaze

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import android.view.WindowManager
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Low-power front-camera gaze tracker using CameraX `ImageAnalysis` (`480x360` binned readout,
 * latest-frame backpressure, tunable 10–30 Hz cadence) + MediaPipe [FaceLandmarker] + gravity sensor.
 *
 * Separates the vertical gaze estimator signal from posture/distance features ([GazePoseFeatures])
 * and tags every sample with a monotonic session generation so late callbacks from a stopped or
 * sleeping session are discarded.
 */
class GazeTrackerEngine(
    private val context: Context,
) {
    private val _samples = MutableStateFlow(GazeFrameSample())
    val samples: StateFlow<GazeFrameSample> = _samples.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private var cameraProvider: ProcessCameraProvider? = null
    private var analysisUseCase: ImageAnalysis? = null
    private var faceLandmarker: FaceLandmarker? = null
    private var executor: ExecutorService? = null
    private val started = AtomicBoolean(false)
    private val generationCounter = AtomicLong(0L)

    val currentSessionGeneration: Long
        get() = generationCounter.get()

    @Volatile
    private var targetMinFrameIntervalMs: Long = DEFAULT_MIN_FRAME_INTERVAL_MS

    @Volatile
    private var lastAnalyzedMs: Long = 0L

    @Volatile
    private var smoothedFps: Float = 0f

    @Volatile
    private var frontCameraId: String = ""

    // Gravity sensor state (unregistered immediately on stop/sleep).
    private var sensorManager: SensorManager? = null
    private var usingAccelerometerFallback: Boolean = false

    @Volatile
    private var latestGravityX: Float = 0f

    @Volatile
    private var latestGravityY: Float = 0f

    @Volatile
    private var latestGravityZ: Float = 0f

    @Volatile
    private var latestGravityTimestampMs: Long = 0L

    private val gravityListener =
        object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val values = event.values ?: return
                if (values.size < 3) return
                val nowMs = SystemClock.uptimeMillis()
                if (usingAccelerometerFallback) {
                    val norm = sqrt(values[0] * values[0] + values[1] * values[1] + values[2] * values[2])
                    // Ignore unstable high-acceleration motion when falling back to accelerometer.
                    if (abs(norm - SensorManager.GRAVITY_EARTH) > 2.2f) return
                    val alpha = 0.2f
                    if (latestGravityTimestampMs == 0L) {
                        latestGravityX = values[0]
                        latestGravityY = values[1]
                        latestGravityZ = values[2]
                    } else {
                        latestGravityX += alpha * (values[0] - latestGravityX)
                        latestGravityY += alpha * (values[1] - latestGravityY)
                        latestGravityZ += alpha * (values[2] - latestGravityZ)
                    }
                } else {
                    latestGravityX = values[0]
                    latestGravityY = values[1]
                    latestGravityZ = values[2]
                }
                latestGravityTimestampMs = nowMs
            }

            override fun onAccuracyChanged(
                sensor: Sensor?,
                accuracy: Int,
            ) = Unit
        }

    fun setTargetAnalysisFps(fps: Int) {
        val clamped = fps.coerceIn(8, 30)
        targetMinFrameIntervalMs = (1000L / clamped.toLong()).coerceAtLeast(33L)
    }

    @SuppressLint("UnsafeOptInUsageError")
    fun start(
        lifecycleOwner: LifecycleOwner,
        modelFile: File,
        targetFps: Int = 10,
    ) {
        setTargetAnalysisFps(targetFps)
        if (!started.compareAndSet(false, true)) return
        val sessionGen = generationCounter.incrementAndGet()
        _errorMessage.value = null
        lastAnalyzedMs = 0L
        smoothedFps = 0f
        frontCameraId = findFrontCameraId(context).orEmpty()
        registerGravitySensor()

        val analysisExecutor = Executors.newSingleThreadExecutor()
        executor = analysisExecutor

        runCatching {
            val baseOptions =
                BaseOptions
                    .builder()
                    .setModelAssetPath(modelFile.absolutePath)
                    .build()
            val options =
                FaceLandmarker.FaceLandmarkerOptions
                    .builder()
                    .setBaseOptions(baseOptions)
                    .setRunningMode(RunningMode.IMAGE)
                    .setNumFaces(1)
                    .setMinFaceDetectionConfidence(0.45f)
                    .setMinFacePresenceConfidence(0.45f)
                    .setMinTrackingConfidence(0.45f)
                    .setOutputFaceBlendshapes(false)
                    .setOutputFacialTransformationMatrixes(true)
                    .build()
            faceLandmarker = FaceLandmarker.createFromOptions(context, options)
        }.onFailure { err ->
            Log.e(TAG, "Failed to initialize FaceLandmarker", err)
            started.set(false)
            unregisterGravitySensor()
            _errorMessage.value =
                err.message
                    ?: err.cause?.message
                    ?: err.cause?.javaClass?.simpleName
                    ?: err.javaClass.simpleName
            analysisExecutor.shutdown()
            executor = null
            return
        }

        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener(
            {
                if (!started.get() || generationCounter.get() != sessionGen) return@addListener
                runCatching {
                    val provider = providerFuture.get()
                    cameraProvider = provider
                    val resolutionSelector =
                        ResolutionSelector
                            .Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(TARGET_WIDTH, TARGET_HEIGHT),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                                ),
                            ).build()

                    val builder =
                        ImageAnalysis
                            .Builder()
                            .setResolutionSelector(resolutionSelector)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)

                    findFrontCameraFpsRange(context, targetFps)?.let { fpsRange ->
                        Camera2Interop
                            .Extender(builder)
                            .setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange)
                    }

                    val analysis = builder.build()
                    analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                        processFrame(imageProxy, sessionGen)
                    }
                    analysisUseCase = analysis
                    provider.unbindAll()
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_FRONT_CAMERA,
                        analysis,
                    )
                }.onFailure { err ->
                    Log.e(TAG, "Unable to start front camera", err)
                    _errorMessage.value = err.message ?: "Unable to start front camera"
                    stop()
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    fun stop() {
        // Always bump generation on stop so any in-flight analyzer callback is invalidated immediately.
        generationCounter.incrementAndGet()
        if (!started.compareAndSet(true, false)) {
            unregisterGravitySensor()
            return
        }
        unregisterGravitySensor()
        analysisUseCase?.clearAnalyzer()
        analysisUseCase = null
        runCatching { cameraProvider?.unbindAll() }
        cameraProvider = null
        val landmarker = faceLandmarker
        faceLandmarker = null
        val exec = executor
        executor = null
        if (exec != null) {
            exec.execute {
                runCatching { landmarker?.close() }
            }
            exec.shutdown()
        } else {
            runCatching { landmarker?.close() }
        }
        _samples.value = GazeFrameSample(sessionGeneration = generationCounter.get())
    }

    private fun registerGravitySensor() {
        runCatching {
            val mgr = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
            sensorManager = mgr
            latestGravityTimestampMs = 0L
            val gravitySensor = mgr.getDefaultSensor(Sensor.TYPE_GRAVITY)
            if (gravitySensor != null) {
                usingAccelerometerFallback = false
                mgr.registerListener(gravityListener, gravitySensor, SensorManager.SENSOR_DELAY_NORMAL)
            } else {
                val accel = mgr.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                if (accel != null) {
                    usingAccelerometerFallback = true
                    mgr.registerListener(gravityListener, accel, SensorManager.SENSOR_DELAY_NORMAL)
                }
            }
        }
    }

    private fun unregisterGravitySensor() {
        runCatching {
            sensorManager?.unregisterListener(gravityListener)
        }
        sensorManager = null
        latestGravityTimestampMs = 0L
    }

    private fun processFrame(
        imageProxy: ImageProxy,
        sessionGen: Long,
    ) {
        try {
            if (!started.get() || generationCounter.get() != sessionGen) return
            val captureMs = SystemClock.uptimeMillis()
            if (captureMs - lastAnalyzedMs < targetMinFrameIntervalMs) return
            val dtMs = (captureMs - lastAnalyzedMs).coerceAtLeast(1L)
            lastAnalyzedMs = captureMs
            val instantFps = 1000f / dtMs.toFloat()
            smoothedFps = if (smoothedFps == 0f) instantFps else smoothedFps * 0.8f + instantFps * 0.2f

            val landmarker = faceLandmarker ?: return
            val uprightBitmap = imageProxyToUprightBitmap(imageProxy) ?: return
            val cropAspect =
                if (uprightBitmap.height > 0) {
                    uprightBitmap.width.toFloat() / uprightBitmap.height.toFloat()
                } else {
                    4f / 3f
                }
            val mpImage = BitmapImageBuilder(uprightBitmap).build()
            val result = landmarker.detect(mpImage)
            val completedMs = SystemClock.uptimeMillis()
            if (!started.get() || generationCounter.get() != sessionGen) return

            val displayRotationDeg = readDisplayRotationDegrees(context)
            val gravityVec =
                if (latestGravityTimestampMs > 0L && completedMs - latestGravityTimestampMs <= MAX_GRAVITY_AGE_MS) {
                    GazeCoordinateTransform.remapGravityToDisplay(
                        gx = latestGravityX,
                        gy = latestGravityY,
                        gz = latestGravityZ,
                        displayRotationDegrees = displayRotationDeg,
                    )
                } else {
                    null
                }

            _samples.value =
                extractGazeSample(
                    result = result,
                    fps = smoothedFps,
                    captureMs = captureMs,
                    completedMs = completedMs,
                    sessionGeneration = sessionGen,
                    cameraId = frontCameraId,
                    displayRotationDegrees = displayRotationDeg,
                    cropAspectRatio = cropAspect,
                    frontCameraMirrored = true,
                    gravityDisplay = gravityVec,
                )
        } catch (err: Throwable) {
            Log.e(TAG, "Gaze frame processing error", err)
            if (_errorMessage.value == null) {
                _errorMessage.value = err.message ?: err::class.java.simpleName
            }
        } finally {
            imageProxy.close()
        }
    }

    private fun imageProxyToUprightBitmap(imageProxy: ImageProxy): Bitmap? {
        val raw = imageProxy.toBitmap()
        val rotation = imageProxy.imageInfo.rotationDegrees
        if (rotation == 0) return raw
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, false)
        if (rotated !== raw) raw.recycle()
        return rotated
    }

    companion object {
        private const val TAG = "GazeTrackerEngine"
        private const val TARGET_WIDTH = 480
        private const val TARGET_HEIGHT = 360
        private const val DEFAULT_MIN_FRAME_INTERVAL_MS = 100L // ~10 Hz default
        private const val MAX_GRAVITY_AGE_MS = 1_500L

        // MediaPipe FaceLandmarker 478-landmark indices (with iris refinement).
        private const val LEFT_EYE_TOP = 159
        private const val LEFT_EYE_BOTTOM = 145
        private const val LEFT_EYE_OUTER = 33
        private const val LEFT_EYE_INNER = 133
        private const val LEFT_IRIS_CENTER = 468
        private const val LEFT_IRIS_RIGHT = 469
        private const val LEFT_IRIS_TOP = 470
        private const val LEFT_IRIS_LEFT = 471
        private const val LEFT_IRIS_BOTTOM = 472

        private const val RIGHT_EYE_TOP = 386
        private const val RIGHT_EYE_BOTTOM = 374
        private const val RIGHT_EYE_OUTER = 263
        private const val RIGHT_EYE_INNER = 362
        private const val RIGHT_IRIS_CENTER = 473
        private const val RIGHT_IRIS_RIGHT = 474
        private const val RIGHT_IRIS_TOP = 475
        private const val RIGHT_IRIS_LEFT = 476
        private const val RIGHT_IRIS_BOTTOM = 477

        private const val MIN_EYE_ASPECT_RATIO_OPEN = 0.14f
        private const val MAX_EYE_AGREEMENT_ERROR = 0.32f
        private const val MAX_YAW_FOR_SCALE_RAD = 0.62f // ~35 deg

        internal fun extractGazeSample(
            result: FaceLandmarkerResult,
            fps: Float,
            captureMs: Long,
            completedMs: Long = captureMs,
            sessionGeneration: Long = 0L,
            cameraId: String = "",
            displayRotationDegrees: Int = 0,
            cropAspectRatio: Float = 4f / 3f,
            frontCameraMirrored: Boolean = true,
            gravityDisplay: GazeCoordinateTransform.Vec3? = null,
        ): GazeFrameSample {
            val faces = result.faceLandmarks()
            if (faces.isNullOrEmpty()) {
                return GazeFrameSample(
                    faceDetected = false,
                    eyesOpen = false,
                    confidence = 0f,
                    fps = fps,
                    timestampMs = completedMs,
                    captureTimestampMs = captureMs,
                    inferenceCompletedMs = completedMs,
                    sessionGeneration = sessionGeneration,
                    cameraId = cameraId,
                    displayRotationDegrees = displayRotationDegrees,
                    cropAspectRatio = cropAspectRatio,
                    frontCameraMirrored = frontCameraMirrored,
                )
            }
            val lm = faces[0]
            if (lm.size <= RIGHT_IRIS_BOTTOM) {
                return GazeFrameSample(
                    faceDetected = true,
                    eyesOpen = false,
                    confidence = 0.2f,
                    fps = fps,
                    timestampMs = completedMs,
                    captureTimestampMs = captureMs,
                    inferenceCompletedMs = completedMs,
                    sessionGeneration = sessionGeneration,
                    cameraId = cameraId,
                    displayRotationDegrees = displayRotationDegrees,
                    cropAspectRatio = cropAspectRatio,
                    frontCameraMirrored = frontCameraMirrored,
                )
            }

            // Per-eye aperture and Eye Aspect Ratio (EAR).
            val leftW = hypot(lm[LEFT_EYE_OUTER].x() - lm[LEFT_EYE_INNER].x(), lm[LEFT_EYE_OUTER].y() - lm[LEFT_EYE_INNER].y())
            val leftH = hypot(lm[LEFT_EYE_TOP].x() - lm[LEFT_EYE_BOTTOM].x(), lm[LEFT_EYE_TOP].y() - lm[LEFT_EYE_BOTTOM].y())
            val rightW =
                hypot(lm[RIGHT_EYE_OUTER].x() - lm[RIGHT_EYE_INNER].x(), lm[RIGHT_EYE_OUTER].y() - lm[RIGHT_EYE_INNER].y())
            val rightH =
                hypot(lm[RIGHT_EYE_TOP].x() - lm[RIGHT_EYE_BOTTOM].x(), lm[RIGHT_EYE_TOP].y() - lm[RIGHT_EYE_BOTTOM].y())

            val leftEar = leftH / leftW.coerceAtLeast(1e-4f)
            val rightEar = rightH / rightW.coerceAtLeast(1e-4f)
            val leftOpen = leftEar >= MIN_EYE_ASPECT_RATIO_OPEN && leftH >= 0.004f
            val rightOpen = rightEar >= MIN_EYE_ASPECT_RATIO_OPEN && rightH >= 0.004f

            // Eye-corner-referenced vertical iris position (roll-invariant and immune to upper-eyelid droop
            // when looking down) combined with normalized eyelid aperture ratio.
            val leftCornerDrop =
                computeCornerReferencedIrisDrop(
                    outerX = lm[LEFT_EYE_OUTER].x(),
                    outerY = lm[LEFT_EYE_OUTER].y(),
                    innerX = lm[LEFT_EYE_INNER].x(),
                    innerY = lm[LEFT_EYE_INNER].y(),
                    irisX = lm[LEFT_IRIS_CENTER].x(),
                    irisY = lm[LEFT_IRIS_CENTER].y(),
                    eyeWidth = leftW,
                )
            val rightCornerDrop =
                computeCornerReferencedIrisDrop(
                    outerX = lm[RIGHT_EYE_OUTER].x(),
                    outerY = lm[RIGHT_EYE_OUTER].y(),
                    innerX = lm[RIGHT_EYE_INNER].x(),
                    innerY = lm[RIGHT_EYE_INNER].y(),
                    irisX = lm[RIGHT_IRIS_CENTER].x(),
                    irisY = lm[RIGHT_IRIS_CENTER].y(),
                    eyeWidth = rightW,
                )

            val leftApertureRatio =
                ((lm[LEFT_IRIS_CENTER].y() - lm[LEFT_EYE_TOP].y()) / (lm[LEFT_EYE_BOTTOM].y() - lm[LEFT_EYE_TOP].y()).coerceAtLeast(1e-4f))
                    .coerceIn(-0.5f, 1.5f)
            val rightApertureRatio =
                (
                    (lm[RIGHT_IRIS_CENTER].y() - lm[RIGHT_EYE_TOP].y()) /
                        (lm[RIGHT_EYE_BOTTOM].y() - lm[RIGHT_EYE_TOP].y()).coerceAtLeast(1e-4f)
                ).coerceIn(-0.5f, 1.5f)

            val leftIrisRatio = leftCornerDrop * 2.2f + leftApertureRatio * 0.45f
            val rightIrisRatio = rightCornerDrop * 2.2f + rightApertureRatio * 0.45f

            val agreementErr = abs(leftApertureRatio - rightApertureRatio)
            val bothValidAndConsistent = leftOpen && rightOpen && agreementErr <= MAX_EYE_AGREEMENT_ERROR
            val singleEyeValid = (leftOpen xor rightOpen) && max(leftEar, rightEar) >= MIN_EYE_ASPECT_RATIO_OPEN * 1.25f

            val eyesOpen = bothValidAndConsistent || singleEyeValid
            val irisVertical =
                when {
                    bothValidAndConsistent -> (leftIrisRatio + rightIrisRatio) * 0.5f
                    leftOpen && !rightOpen -> leftIrisRatio
                    rightOpen && !leftOpen -> rightIrisRatio
                    else -> (leftIrisRatio + rightIrisRatio) * 0.5f
                }
            val eyeQuality =
                when {
                    bothValidAndConsistent -> (1f - (agreementErr / MAX_EYE_AGREEMENT_ERROR) * 0.35f).coerceIn(0.6f, 1f)
                    singleEyeValid -> 0.55f
                    else -> 0.1f
                }

            // Decode 3D head pose (pitch, yaw, roll) from MediaPipe's 4x4 facial transform matrix,
            // auto-detecting row-major vs column-major layout via translation element magnitudes.
            // MediaPipe uses right-handed OpenGL axes (+X right, +Y up, +Z toward camera), so nodding
            // down produces positive rotation around +X (r21 > 0), matching irisVertical's direction.
            // Missing matrix is marked unavailable (never zero-filled).
            val matrix =
                result
                    .facialTransformationMatrixes()
                    .orElse(emptyList())
                    .firstOrNull()
                    ?.takeIf { it.size >= 16 }
            val decodedPose = matrix?.let(::decodeHeadPoseRad)
            val hasHeadPose = decodedPose != null
            val pitchRad = decodedPose?.first ?: 0f
            val yawRad = decodedPose?.second ?: 0f
            val rollRad = decodedPose?.third ?: 0f

            // Relative iris diameter & inter-eye separation (rejected when foreshortened or implausible).
            val leftIrisDiam =
                (
                    hypot(lm[LEFT_IRIS_RIGHT].x() - lm[LEFT_IRIS_LEFT].x(), lm[LEFT_IRIS_RIGHT].y() - lm[LEFT_IRIS_LEFT].y()) +
                        hypot(lm[LEFT_IRIS_BOTTOM].x() - lm[LEFT_IRIS_TOP].x(), lm[LEFT_IRIS_BOTTOM].y() - lm[LEFT_IRIS_TOP].y())
                ) * 0.5f
            val rightIrisDiam =
                (
                    hypot(lm[RIGHT_IRIS_RIGHT].x() - lm[RIGHT_IRIS_LEFT].x(), lm[RIGHT_IRIS_RIGHT].y() - lm[RIGHT_IRIS_LEFT].y()) +
                        hypot(lm[RIGHT_IRIS_BOTTOM].x() - lm[RIGHT_IRIS_TOP].x(), lm[RIGHT_IRIS_BOTTOM].y() - lm[RIGHT_IRIS_TOP].y())
                ) * 0.5f
            val relativeIrisScale = (leftIrisDiam + rightIrisDiam) * 0.5f
            val interEyeSep =
                hypot(
                    lm[RIGHT_IRIS_CENTER].x() - lm[LEFT_IRIS_CENTER].x(),
                    lm[RIGHT_IRIS_CENTER].y() - lm[LEFT_IRIS_CENTER].y(),
                )
            val notForeshortened = !hasHeadPose || abs(yawRad) <= MAX_YAW_FOR_SCALE_RAD
            val hasRelativeScale =
                bothValidAndConsistent &&
                    notForeshortened &&
                    relativeIrisScale in 0.005f..0.20f &&
                    interEyeSep in 0.04f..0.75f

            // Normalized face center in upright display coordinates (mirrored once for front camera).
            val rawCenterX = (lm[LEFT_EYE_OUTER].x() + lm[RIGHT_EYE_OUTER].x()) * 0.5f
            val rawCenterY = (lm[LEFT_EYE_OUTER].y() + lm[RIGHT_EYE_OUTER].y()) * 0.5f
            val mappedCenter =
                GazeCoordinateTransform.mapCameraPointToDisplay(
                    normalizedX = rawCenterX,
                    normalizedY = rawCenterY,
                    frontCameraMirrored = frontCameraMirrored,
                )

            val poseFeatures =
                GazePoseFeatures(
                    pitchRad = pitchRad,
                    yawRad = yawRad,
                    rollRad = rollRad,
                    hasHeadPose = hasHeadPose,
                    relativeIrisScale = if (hasRelativeScale) relativeIrisScale else 0f,
                    interEyeSeparation = if (hasRelativeScale) interEyeSep else 0f,
                    hasRelativeScale = hasRelativeScale,
                    gravityX = gravityDisplay?.x ?: 0f,
                    gravityY = gravityDisplay?.y ?: 1f,
                    gravityZ = gravityDisplay?.z ?: 0f,
                    hasGravity = gravityDisplay != null,
                    faceCenterX = mappedCenter.x,
                    faceCenterY = mappedCenter.y,
                    hasFaceCenter = true,
                )

            // Fused vertical gaze signal: both irisVertical and pitchRad increase when looking downward.
            val fusedSignal = irisVertical + (if (hasHeadPose) pitchRad * 0.95f else 0f)
            return GazeFrameSample(
                rawSignal = fusedSignal,
                faceDetected = true,
                eyesOpen = eyesOpen,
                confidence = if (eyesOpen) eyeQuality else 0.25f,
                fps = fps,
                timestampMs = completedMs,
                irisVerticalNormalized = irisVertical,
                leftIrisVertical = leftIrisRatio,
                rightIrisVertical = rightIrisRatio,
                leftEyeOpenness = leftEar,
                rightEyeOpenness = rightEar,
                eyeAgreementError = agreementErr,
                eyeQuality = eyeQuality,
                poseFeatures = poseFeatures,
                captureTimestampMs = captureMs,
                inferenceCompletedMs = completedMs,
                sessionGeneration = sessionGeneration,
                cameraId = cameraId,
                displayRotationDegrees = displayRotationDegrees,
                cropAspectRatio = cropAspectRatio,
                frontCameraMirrored = frontCameraMirrored,
            )
        }

        /**
         * Projects the iris center onto the downward normal of the bone-anchored eye-corner axis
         * (normalized by eye width). Positive values mean looking down; roll-invariant and immune
         * to upper-eyelid droop cancelling vertical iris motion.
         */
        internal fun computeCornerReferencedIrisDrop(
            outerX: Float,
            outerY: Float,
            innerX: Float,
            innerY: Float,
            irisX: Float,
            irisY: Float,
            eyeWidth: Float,
        ): Float {
            val safeWidth = eyeWidth.coerceAtLeast(1e-4f)
            val leftX: Float
            val leftY: Float
            val rightX: Float
            val rightY: Float
            if (outerX <= innerX) {
                leftX = outerX
                leftY = outerY
                rightX = innerX
                rightY = innerY
            } else {
                leftX = innerX
                leftY = innerY
                rightX = outerX
                rightY = outerY
            }
            val ux = (rightX - leftX) / safeWidth
            val uy = (rightY - leftY) / safeWidth
            // Downward unit normal in upright display coordinates (+X right, +Y down).
            val vx = -uy
            val vy = ux
            val midX = (leftX + rightX) * 0.5f
            val midY = (leftY + rightY) * 0.5f
            return (((irisX - midX) * vx + (irisY - midY) * vy) / safeWidth).coerceIn(-0.6f, 0.6f)
        }

        /**
         * Decodes `(pitchRad, yawRad, rollRad)` from a 4x4 facial transformation matrix,
         * auto-detecting row-major vs column-major storage via translation components.
         * Positive pitch corresponds to nodding downward toward the bottom of the screen.
         */
        internal fun decodeHeadPoseRad(matrix: FloatArray): Triple<Float, Float, Float>? {
            if (matrix.size < 16) return null
            val rowTrans = abs(matrix[3]) + abs(matrix[7]) + abs(matrix[11])
            val colTrans = abs(matrix[12]) + abs(matrix[13]) + abs(matrix[14])
            val isRowMajor = rowTrans > colTrans
            val r00 = matrix[0].toDouble()
            val r10 = (if (isRowMajor) matrix[4] else matrix[1]).toDouble()
            val r20 = (if (isRowMajor) matrix[8] else matrix[2]).toDouble()
            val r21 = (if (isRowMajor) matrix[9] else matrix[6]).toDouble()
            val r22 = matrix[10].toDouble()
            val p = atan2(r21, r22).toFloat()
            val y = asin((-r20).coerceIn(-1.0, 1.0)).toFloat()
            val r = atan2(r10, r00).toFloat()
            return if (p.isFinite() && y.isFinite() && r.isFinite()) Triple(p, y, r) else null
        }

        private fun readDisplayRotationDegrees(context: Context): Int =
            runCatching {
                val rot =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        context.display.rotation
                    } else {
                        @Suppress("DEPRECATION")
                        (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.rotation
                    } ?: Surface.ROTATION_0
                when (rot) {
                    Surface.ROTATION_90 -> 90
                    Surface.ROTATION_180 -> 180
                    Surface.ROTATION_270 -> 270
                    else -> 0
                }
            }.getOrDefault(0)

        private fun findFrontCameraId(context: Context): String? =
            runCatching {
                val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
                manager.cameraIdList.firstOrNull { id ->
                    val chars = manager.getCameraCharacteristics(id)
                    chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
                }
            }.getOrNull()

        private fun findFrontCameraFpsRange(
            context: Context,
            targetFps: Int,
        ): Range<Int>? =
            runCatching {
                val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
                for (id in manager.cameraIdList) {
                    val chars = manager.getCameraCharacteristics(id)
                    if (chars.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_FRONT) {
                        continue
                    }
                    val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: continue
                    val desired = targetFps.coerceIn(10, 30)
                    return ranges
                        .filter { it.upper >= desired }
                        .minWithOrNull(compareBy<Range<Int>> { it.upper }.thenBy { it.lower })
                        ?: ranges.maxByOrNull { it.upper }
                }
                null
            }.getOrNull()
    }
}
