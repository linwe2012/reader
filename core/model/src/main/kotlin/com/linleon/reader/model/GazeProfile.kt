package com.linleon.reader.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** Selection policy for saved gaze calibration profiles. */
enum class GazeProfileSelectionPolicy {
    /** Automatically select the closest reliable compatible profile when Auto matching is enabled. */
    AUTO,

    /** Stay locked to [GazeProfileStoreState.lockedProfileId] (still enforces tracking safety checks). */
    LOCKED,
}

/**
 * Compact statistical summary of how the phone was held relative to the face during calibration.
 * Contains no camera frames, landmarks, iris textures, or biometric templates.
 */
data class GazePoseSignature(
    val pitchRad: Float = 0f,
    val yawRad: Float = 0f,
    val rollRad: Float = 0f,
    val pitchSpreadRad: Float = 0.05f,
    val yawSpreadRad: Float = 0.06f,
    val rollSpreadRad: Float = 0.06f,
    val relativeIrisScale: Float = 0f,
    val relativeIrisScaleSpread: Float = 0.04f,
    val interEyeSeparation: Float = 0f,
    val interEyeSeparationSpread: Float = 0.04f,
    val gravityX: Float = 0f,
    val gravityY: Float = 1f,
    val gravityZ: Float = 0f,
    val gravitySpreadRad: Float = 0.08f,
    val faceCenterX: Float = 0.5f,
    val faceCenterY: Float = 0.5f,
    val faceCenterSpread: Float = 0.05f,
    val availableGroupsMask: Int = 0,
) {
    val hasHeadPose: Boolean
        get() = (availableGroupsMask and GROUP_HEAD_POSE) != 0

    val hasRelativeScale: Boolean
        get() = (availableGroupsMask and GROUP_RELATIVE_SCALE) != 0 && relativeIrisScale > 0f

    val hasGravity: Boolean
        get() = (availableGroupsMask and GROUP_GRAVITY) != 0

    val hasFaceCenter: Boolean
        get() = (availableGroupsMask and GROUP_FACE_CENTER) != 0

    companion object {
        const val GROUP_HEAD_POSE: Int = 1 shl 0
        const val GROUP_RELATIVE_SCALE: Int = 1 shl 1
        const val GROUP_GRAVITY: Int = 1 shl 2
        const val GROUP_FACE_CENTER: Int = 1 shl 3
    }
}

/** Fitted vertical gaze mapping and held-out validation metrics for a reading posture profile. */
data class GazeCalibrationModel(
    val slope: Float,
    val intercept: Float,
    val minValidSignal: Float,
    val maxValidSignal: Float,
    val rSquared: Float,
    val medianAbsError: Float,
    val maxHeldOutError: Float,
    val sampleCount: Int,
    val eyeValidFraction: Float,
) {
    fun mapToScreenY(signal: Float): Float = (slope * signal + intercept).coerceIn(0f, 1f)

    fun isExtrapolating(
        signal: Float,
        marginFraction: Float = 0.35f,
    ): Boolean {
        val span = (maxValidSignal - minValidSignal).coerceAtLeast(1e-4f)
        val pad = span * marginFraction
        return signal < minValidSignal - pad || signal > maxValidSignal + pad
    }
}

/** Device-local gaze calibration profile describing a reading posture (e.g. Sitting, Lying down). */
data class GazeCalibrationProfile(
    val id: String,
    val label: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val estimatorVersion: Int = CURRENT_ESTIMATOR_VERSION,
    val featureVersion: Int = CURRENT_FEATURE_VERSION,
    val cameraId: String = "",
    val displayRotationDegrees: Int = 0,
    val cropAspectRatio: Float = 4f / 3f,
    val frontCameraMirrored: Boolean = true,
    val model: GazeCalibrationModel,
    val pose: GazePoseSignature,
) {
    val isVersionCompatible: Boolean
        get() =
            schemaVersion == CURRENT_SCHEMA_VERSION &&
                estimatorVersion == CURRENT_ESTIMATOR_VERSION &&
                featureVersion == CURRENT_FEATURE_VERSION

    fun isGeometryCompatible(
        activeCameraId: String,
        activeDisplayRotationDegrees: Int,
    ): Boolean {
        if (!isVersionCompatible) return false
        if (cameraId.isNotBlank() && activeCameraId.isNotBlank() && cameraId != activeCameraId) return false
        if (displayRotationDegrees != activeDisplayRotationDegrees) return false
        return true
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 1
        const val CURRENT_ESTIMATOR_VERSION: Int = 1
        const val CURRENT_FEATURE_VERSION: Int = 1
    }
}

/** Atomic snapshot of all persisted gaze profiles and selection policy. */
data class GazeProfileStoreState(
    val profiles: List<GazeCalibrationProfile> = emptyList(),
    val policy: GazeProfileSelectionPolicy = GazeProfileSelectionPolicy.LOCKED,
    val lockedProfileId: String? = null,
    val corruptedRecordCount: Int = 0,
) {
    val compatibleProfiles: List<GazeCalibrationProfile>
        get() = profiles.filter { it.isVersionCompatible }

    val lockedProfile: GazeCalibrationProfile?
        get() = lockedProfileId?.let { id -> profiles.firstOrNull { it.id == id } }
}

/** Device-local repository for gaze calibration profiles (excluded from backups and sync). */
interface GazeProfileRepository {
    val state: Flow<GazeProfileStoreState>

    suspend fun upsertProfile(
        profile: GazeCalibrationProfile,
        selectAsLocked: Boolean = false,
    )

    suspend fun renameProfile(
        profileId: String,
        newLabel: String,
    )

    suspend fun deleteProfile(profileId: String)

    suspend fun setSelectionPolicy(
        policy: GazeProfileSelectionPolicy,
        lockedProfileId: String? = null,
    )

    suspend fun clearAll()

    companion object {
        val NoOp: GazeProfileRepository =
            object : GazeProfileRepository {
                override val state: Flow<GazeProfileStoreState> = flowOf(GazeProfileStoreState())

                override suspend fun upsertProfile(
                    profile: GazeCalibrationProfile,
                    selectAsLocked: Boolean,
                ) = Unit

                override suspend fun renameProfile(
                    profileId: String,
                    newLabel: String,
                ) = Unit

                override suspend fun deleteProfile(profileId: String) = Unit

                override suspend fun setSelectionPolicy(
                    policy: GazeProfileSelectionPolicy,
                    lockedProfileId: String?,
                ) = Unit

                override suspend fun clearAll() = Unit
            }
    }
}

/**
 * Pure-Kotlin line-delimited codec for [GazeCalibrationProfile] lists.
 * Tolerates corrupted individual records by skipping them and reporting [DecodeResult.corruptedCount]
 * while preserving all valid profiles.
 */
object GazeProfileCodec {
    private const val EXPECTED_FIELDS = 38

    data class DecodeResult(
        val profiles: List<GazeCalibrationProfile>,
        val corruptedCount: Int,
    )

    fun encode(profiles: List<GazeCalibrationProfile>): String =
        profiles.joinToString("\n") { p ->
            listOf(
                escape(p.id),
                escape(p.label),
                p.createdAtEpochMs.toString(),
                p.updatedAtEpochMs.toString(),
                p.schemaVersion.toString(),
                p.estimatorVersion.toString(),
                p.featureVersion.toString(),
                escape(p.cameraId),
                p.displayRotationDegrees.toString(),
                p.cropAspectRatio.toString(),
                if (p.frontCameraMirrored) "1" else "0",
                p.model.slope.toString(),
                p.model.intercept.toString(),
                p.model.minValidSignal.toString(),
                p.model.maxValidSignal.toString(),
                p.model.rSquared.toString(),
                p.model.medianAbsError.toString(),
                p.model.maxHeldOutError.toString(),
                p.model.sampleCount.toString(),
                p.model.eyeValidFraction.toString(),
                p.pose.pitchRad.toString(),
                p.pose.yawRad.toString(),
                p.pose.rollRad.toString(),
                p.pose.pitchSpreadRad.toString(),
                p.pose.yawSpreadRad.toString(),
                p.pose.rollSpreadRad.toString(),
                p.pose.relativeIrisScale.toString(),
                p.pose.relativeIrisScaleSpread.toString(),
                p.pose.interEyeSeparation.toString(),
                p.pose.interEyeSeparationSpread.toString(),
                p.pose.gravityX.toString(),
                p.pose.gravityY.toString(),
                p.pose.gravityZ.toString(),
                p.pose.gravitySpreadRad.toString(),
                p.pose.faceCenterX.toString(),
                p.pose.faceCenterY.toString(),
                p.pose.faceCenterSpread.toString(),
                p.pose.availableGroupsMask.toString(),
            ).joinToString("\t")
        }

    fun decode(raw: String?): DecodeResult {
        if (raw.isNullOrBlank()) return DecodeResult(emptyList(), 0)
        val profiles = mutableListOf<GazeCalibrationProfile>()
        var corrupted = 0
        for (line in raw.lineSequence()) {
            if (line.isBlank()) continue
            val parsed = decodeLine(line)
            if (parsed != null) {
                profiles += parsed
            } else {
                corrupted += 1
            }
        }
        return DecodeResult(profiles = profiles, corruptedCount = corrupted)
    }

    private fun decodeLine(line: String): GazeCalibrationProfile? {
        val parts = line.split('\t')
        if (parts.size < EXPECTED_FIELDS) return null
        val id = unescape(parts[0]).trim()
        val label = unescape(parts[1]).trim()
        if (id.isEmpty() || label.isEmpty()) return null
        val createdAt = parts[2].toLongOrNull() ?: return null
        val updatedAt = parts[3].toLongOrNull() ?: return null
        val schemaVersion = parts[4].toIntOrNull() ?: return null
        val estimatorVersion = parts[5].toIntOrNull() ?: return null
        val featureVersion = parts[6].toIntOrNull() ?: return null
        val cameraId = unescape(parts[7])
        val displayRotation = parts[8].toIntOrNull() ?: return null
        val cropAspect = parts[9].toFloatOrNull()?.takeIf { it.isFinite() && it > 0f } ?: return null
        val mirrored = parts[10] != "0"

        val slope = parts[11].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val intercept = parts[12].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val minSignal = parts[13].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val maxSignal = parts[14].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val rSquared = parts[15].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val medianAbsErr = parts[16].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val maxHeldOutErr = parts[17].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val sampleCount = parts[18].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        val eyeValidFrac = parts[19].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null

        val pitch = parts[20].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val yaw = parts[21].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val roll = parts[22].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val pitchSpread = parts[23].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val yawSpread = parts[24].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val rollSpread = parts[25].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val irisScale = parts[26].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val irisScaleSpread = parts[27].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val interEye = parts[28].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val interEyeSpread = parts[29].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val gx = parts[30].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val gy = parts[31].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val gz = parts[32].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val gSpread = parts[33].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val faceX = parts[34].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val faceY = parts[35].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val faceSpread = parts[36].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val availMask = parts[37].toIntOrNull() ?: return null

        return GazeCalibrationProfile(
            id = id,
            label = label,
            createdAtEpochMs = createdAt,
            updatedAtEpochMs = updatedAt,
            schemaVersion = schemaVersion,
            estimatorVersion = estimatorVersion,
            featureVersion = featureVersion,
            cameraId = cameraId,
            displayRotationDegrees = displayRotation,
            cropAspectRatio = cropAspect,
            frontCameraMirrored = mirrored,
            model =
                GazeCalibrationModel(
                    slope = slope,
                    intercept = intercept,
                    minValidSignal = minSignal,
                    maxValidSignal = maxSignal,
                    rSquared = rSquared,
                    medianAbsError = medianAbsErr,
                    maxHeldOutError = maxHeldOutErr,
                    sampleCount = sampleCount,
                    eyeValidFraction = eyeValidFrac,
                ),
            pose =
                GazePoseSignature(
                    pitchRad = pitch,
                    yawRad = yaw,
                    rollRad = roll,
                    pitchSpreadRad = pitchSpread,
                    yawSpreadRad = yawSpread,
                    rollSpreadRad = rollSpread,
                    relativeIrisScale = irisScale,
                    relativeIrisScaleSpread = irisScaleSpread,
                    interEyeSeparation = interEye,
                    interEyeSeparationSpread = interEyeSpread,
                    gravityX = gx,
                    gravityY = gy,
                    gravityZ = gz,
                    gravitySpreadRad = gSpread,
                    faceCenterX = faceX,
                    faceCenterY = faceY,
                    faceCenterSpread = faceSpread,
                    availableGroupsMask = availMask,
                ),
        )
    }

    private fun escape(value: String): String =
        value
            .replace("\\", "\\\\")
            .replace("\t", "\\t")
            .replace("\n", "\\n")
            .replace("\r", "\\r")

    private fun unescape(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                when (value[i + 1]) {
                    '\\' -> sb.append('\\')
                    't' -> sb.append('\t')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    else -> sb.append(value[i + 1])
                }
                i += 2
            } else {
                sb.append(c)
                i += 1
            }
        }
        return sb.toString()
    }
}
