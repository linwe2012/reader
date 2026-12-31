package com.linleon.reader.feature.reader.gaze

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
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
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Low-power front-camera gaze tracker using CameraX `ImageAnalysis` (`480x360` binned readout,
 * lowest hardware AE FPS range, ~8–10 Hz analysis throttle) + MediaPipe [FaceLandmarker].
 *
 * Extracts a fused vertical gaze signal combining:
 * - Normalized vertical iris position within both eye apertures (landmarks 468 & 473)
 * - 3D head pitch from the facial transformation matrix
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

    @Volatile
    private var lastAnalyzedMs: Long = 0L

    @Volatile
    private var smoothedFps: Float = 0f

    @SuppressLint("UnsafeOptInUsageError")
    fun start(
        lifecycleOwner: LifecycleOwner,
        modelFile: File,
    ) {
        if (!started.compareAndSet(false, true)) return
        _errorMessage.value = null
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
                if (!started.get()) return@addListener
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

                    findLowestFrontCameraFpsRange(context)?.let { lowFps ->
                        Camera2Interop
                            .Extender(builder)
                            .setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, lowFps)
                    }

                    val analysis = builder.build()
                    analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                        processFrame(imageProxy)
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
        if (!started.compareAndSet(true, false)) return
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
        _samples.value = GazeFrameSample()
    }

    private fun processFrame(imageProxy: ImageProxy) {
        try {
            val nowMs = SystemClock.uptimeMillis()
            if (nowMs - lastAnalyzedMs < MIN_FRAME_INTERVAL_MS) return
            val dtMs = (nowMs - lastAnalyzedMs).coerceAtLeast(1L)
            lastAnalyzedMs = nowMs
            val instantFps = 1000f / dtMs.toFloat()
            smoothedFps = if (smoothedFps == 0f) instantFps else smoothedFps * 0.8f + instantFps * 0.2f

            val landmarker = faceLandmarker ?: return
            val uprightBitmap = imageProxyToUprightBitmap(imageProxy) ?: return
            val mpImage = BitmapImageBuilder(uprightBitmap).build()
            val result = landmarker.detect(mpImage)
            _samples.value = extractGazeSample(result, smoothedFps, nowMs)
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
        private const val MIN_FRAME_INTERVAL_MS = 100L // ~10 Hz max

        // MediaPipe FaceLandmarker 478-landmark indices (with iris refinement).
        private const val LEFT_EYE_TOP = 159
        private const val LEFT_EYE_BOTTOM = 145
        private const val LEFT_EYE_OUTER = 33
        private const val LEFT_EYE_INNER = 133
        private const val LEFT_IRIS_CENTER = 468

        private const val RIGHT_EYE_TOP = 386
        private const val RIGHT_EYE_BOTTOM = 374
        private const val RIGHT_EYE_OUTER = 263
        private const val RIGHT_EYE_INNER = 362
        private const val RIGHT_IRIS_CENTER = 473

        private const val MIN_EYE_ASPECT_RATIO_OPEN = 0.14f

        internal fun extractGazeSample(
            result: FaceLandmarkerResult,
            fps: Float,
            nowMs: Long,
        ): GazeFrameSample {
            val faces = result.faceLandmarks()
            if (faces.isNullOrEmpty()) {
                return GazeFrameSample(
                    faceDetected = false,
                    eyesOpen = false,
                    confidence = 0f,
                    fps = fps,
                    timestampMs = nowMs,
                )
            }
            val lm = faces[0]
            if (lm.size <= RIGHT_IRIS_CENTER) {
                return GazeFrameSample(
                    faceDetected = true,
                    eyesOpen = false,
                    confidence = 0.2f,
                    fps = fps,
                    timestampMs = nowMs,
                )
            }

            // Compute Eye Aspect Ratio (EAR) for both eyes to detect blinks / eyes closed.
            val leftW = hypot(lm[LEFT_EYE_OUTER].x() - lm[LEFT_EYE_INNER].x(), lm[LEFT_EYE_OUTER].y() - lm[LEFT_EYE_INNER].y())
            val leftH = hypot(lm[LEFT_EYE_TOP].x() - lm[LEFT_EYE_BOTTOM].x(), lm[LEFT_EYE_TOP].y() - lm[LEFT_EYE_BOTTOM].y())
            val rightW =
                hypot(lm[RIGHT_EYE_OUTER].x() - lm[RIGHT_EYE_INNER].x(), lm[RIGHT_EYE_OUTER].y() - lm[RIGHT_EYE_INNER].y())
            val rightH =
                hypot(lm[RIGHT_EYE_TOP].x() - lm[RIGHT_EYE_BOTTOM].x(), lm[RIGHT_EYE_TOP].y() - lm[RIGHT_EYE_BOTTOM].y())
            val ear = ((leftH / leftW.coerceAtLeast(1e-4f)) + (rightH / rightW.coerceAtLeast(1e-4f))) * 0.5f
            val eyesOpen = ear >= MIN_EYE_ASPECT_RATIO_OPEN

            // Normalized vertical iris ratio within eyelid aperture (0 = top, 1 = bottom).
            val leftIrisRatio =
                ((lm[LEFT_IRIS_CENTER].y() - lm[LEFT_EYE_TOP].y()) / (lm[LEFT_EYE_BOTTOM].y() - lm[LEFT_EYE_TOP].y()).coerceAtLeast(1e-4f))
                    .coerceIn(-0.5f, 1.5f)
            val rightIrisRatio =
                (
                    (lm[RIGHT_IRIS_CENTER].y() - lm[RIGHT_EYE_TOP].y()) /
                        (lm[RIGHT_EYE_BOTTOM].y() - lm[RIGHT_EYE_TOP].y()).coerceAtLeast(1e-4f)
                ).coerceIn(-0.5f, 1.5f)
            val irisVertical = (leftIrisRatio + rightIrisRatio) * 0.5f

            // Extract 3D head pitch (radians) from MediaPipe's 4x4 column-major facial transformation matrix.
            val pitchRad =
                result
                    .facialTransformationMatrixes()
                    .orElse(emptyList())
                    .firstOrNull()
                    ?.takeIf { it.size >= 16 }
                    ?.let { m ->
                        // Column-major 4x4: m[6] = R21, m[10] = R22
                        atan2(-m[6].toDouble(), m[10].toDouble()).toFloat()
                    }
                    ?: 0f

            // Fuse iris vertical ratio with head pitch so natural downward glance + head tilt combine cleanly.
            val fusedSignal = irisVertical * 0.65f + pitchRad * 1.15f
            return GazeFrameSample(
                rawSignal = fusedSignal,
                faceDetected = true,
                eyesOpen = eyesOpen,
                confidence = if (eyesOpen) 1f else 0.35f,
                fps = fps,
                timestampMs = nowMs,
            )
        }

        private fun findLowestFrontCameraFpsRange(context: Context): Range<Int>? =
            runCatching {
                val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
                for (id in manager.cameraIdList) {
                    val chars = manager.getCameraCharacteristics(id)
                    if (chars.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_FRONT) {
                        continue
                    }
                    val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: continue
                    return ranges
                        .filter { it.upper >= 10 }
                        .minWithOrNull(compareBy<Range<Int>> { it.upper }.thenBy { it.lower })
                }
                null
            }.getOrNull()
    }
}
