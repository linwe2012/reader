package com.linleon.reader.core.database.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import com.linleon.reader.model.GazeCalibrationModel
import com.linleon.reader.model.GazeCalibrationProfile
import com.linleon.reader.model.GazePoseSignature
import com.linleon.reader.model.GazeProfileCodec
import com.linleon.reader.model.GazeProfileSelectionPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DataStoreGazeProfileRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleProfile(
        id: String,
        label: String,
        schemaVersion: Int = GazeCalibrationProfile.CURRENT_SCHEMA_VERSION,
        slope: Float = 1.2f,
    ): GazeCalibrationProfile =
        GazeCalibrationProfile(
            id = id,
            label = label,
            createdAtEpochMs = 1_700_000_000_000L,
            updatedAtEpochMs = 1_700_000_000_000L,
            schemaVersion = schemaVersion,
            cameraId = "1",
            displayRotationDegrees = 0,
            cropAspectRatio = 4f / 3f,
            frontCameraMirrored = true,
            model =
                GazeCalibrationModel(
                    slope = slope,
                    intercept = 0.25f,
                    minValidSignal = -0.2f,
                    maxValidSignal = 0.6f,
                    rSquared = 0.94f,
                    medianAbsError = 0.04f,
                    maxHeldOutError = 0.09f,
                    sampleCount = 35,
                    eyeValidFraction = 0.96f,
                ),
            pose =
                GazePoseSignature(
                    pitchRad = -0.15f,
                    yawRad = 0.02f,
                    rollRad = 0.01f,
                    relativeIrisScale = 0.032f,
                    interEyeSeparation = 0.24f,
                    gravityX = 0f,
                    gravityY = 0.92f,
                    gravityZ = 0.39f,
                    faceCenterX = 0.51f,
                    faceCenterY = 0.46f,
                    availableGroupsMask =
                        GazePoseSignature.GROUP_HEAD_POSE or
                            GazePoseSignature.GROUP_RELATIVE_SCALE or
                            GazePoseSignature.GROUP_GRAVITY or
                            GazePoseSignature.GROUP_FACE_CENTER,
                ),
        )

    @Test
    fun atomicCreateReplaceRenameDeleteAndSurviveRestart() =
        runBlocking {
            val file = File(tempFolder.root, "gaze_profiles.preferences_pb")
            val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val store1 = PreferenceDataStoreFactory.create(scope = scope1, produceFile = { file })
            val repo1 = DataStoreGazeProfileRepository(store1)

            val sitting = sampleProfile("p1", "Sitting")
            val lying = sampleProfile("p2", "Lying down")
            val standing = sampleProfile("p3", "Standing")

            repo1.upsertProfile(sitting, selectAsLocked = true)
            repo1.upsertProfile(lying, selectAsLocked = false)
            repo1.upsertProfile(standing, selectAsLocked = false)
            repo1.setSelectionPolicy(GazeProfileSelectionPolicy.LOCKED, lockedProfileId = "p2")

            // Duplicate labels allowed because stable ID is the key
            val dupLabel = sampleProfile("p4", "Sitting")
            repo1.upsertProfile(dupLabel)

            // Replace p2 transactionally keeping its ID
            repo1.upsertProfile(lying.copy(model = lying.model.copy(slope = 1.55f)))
            repo1.renameProfile("p2", "Reclining")

            val beforeRestart = repo1.state.first()
            assertEquals(4, beforeRestart.profiles.size)
            assertEquals(GazeProfileSelectionPolicy.LOCKED, beforeRestart.policy)
            assertEquals("p2", beforeRestart.lockedProfileId)
            assertEquals("Reclining", beforeRestart.lockedProfile?.label)
            assertEquals(1.55f, beforeRestart.lockedProfile?.model?.slope ?: 0f, 0.0001f)
            scope1.cancel()

            // Simulate process restart with a fresh DataStore instance on the same file
            val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val store2 = PreferenceDataStoreFactory.create(scope = scope2, produceFile = { file })
            val repo2 = DataStoreGazeProfileRepository(store2)

            val afterRestart = repo2.state.first()
            assertEquals(4, afterRestart.profiles.size)
            assertEquals("p2", afterRestart.lockedProfileId)
            assertEquals("Reclining", afterRestart.lockedProfile?.label)

            // Deleting the locked profile clears the lock while preserving other entries
            repo2.deleteProfile("p2")
            val afterDelete = repo2.state.first()
            assertEquals(3, afterDelete.profiles.size)
            assertNull(afterDelete.lockedProfileId)
            scope2.cancel()
        }

    @Test
    fun corruptedRecordsAreSkippedAndIncompatibleVersionsFlagged() =
        runBlocking {
            val file = File(tempFolder.root, "gaze_corrupt.preferences_pb")
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
            val repo = DataStoreGazeProfileRepository(store)

            val valid = sampleProfile("good", "Sitting")
            val oldSchema = sampleProfile("legacy", "Old", schemaVersion = 99)
            val encoded =
                listOf(
                    GazeProfileCodec.encode(listOf(valid)),
                    "corrupted\tline\twith\tfew\tfields",
                    GazeProfileCodec.encode(listOf(oldSchema)),
                ).joinToString("\n")

            store.edit { prefs ->
                prefs[DataStoreGazeProfileRepository.KEY_PROFILES] = encoded
            }

            val state = repo.state.first()
            assertEquals(2, state.profiles.size)
            assertEquals(1, state.corruptedRecordCount)
            assertEquals(1, state.compatibleProfiles.size)
            assertTrue(state.profiles.first { it.id == "good" }.isVersionCompatible)
            assertFalse(state.profiles.first { it.id == "legacy" }.isVersionCompatible)
            scope.cancel()
        }
}
