package com.linleon.reader.core.database.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.linleon.reader.model.GazeCalibrationProfile
import com.linleon.reader.model.GazeProfileCodec
import com.linleon.reader.model.GazeProfileRepository
import com.linleon.reader.model.GazeProfileSelectionPolicy
import com.linleon.reader.model.GazeProfileStoreState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.File
import java.io.IOException

/**
 * Device-local DataStore implementation of [GazeProfileRepository].
 *
 * Stores profiles and selection policy atomically in `context.noBackupFilesDir` so gaze
 * calibrations stay strictly on-device and are excluded from both Android Auto Backup
 * and Reader's explicit JSON backup/export format.
 */
class DataStoreGazeProfileRepository(
    private val dataStore: DataStore<Preferences>,
) : GazeProfileRepository {
    constructor(context: Context) : this(createDeviceLocalDataStore(context.applicationContext))

    override val state: Flow<GazeProfileStoreState> =
        dataStore.data
            .catch { error ->
                if (error is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw error
                }
            }.map { prefs -> decodeState(prefs) }

    override suspend fun upsertProfile(
        profile: GazeCalibrationProfile,
        selectAsLocked: Boolean,
    ) {
        dataStore.edit { prefs ->
            val current = GazeProfileCodec.decode(prefs[KEY_PROFILES]).profiles
            val idx = current.indexOfFirst { it.id == profile.id }
            val updated =
                if (idx >= 0) {
                    current.toMutableList().apply { set(idx, profile) }
                } else {
                    current + profile
                }
            prefs[KEY_PROFILES] = GazeProfileCodec.encode(updated)
            if (selectAsLocked) {
                prefs[KEY_POLICY] = GazeProfileSelectionPolicy.LOCKED.name
                prefs[KEY_LOCKED_PROFILE_ID] = profile.id
            } else if (prefs[KEY_LOCKED_PROFILE_ID].isNullOrBlank() && updated.size == 1) {
                prefs[KEY_POLICY] = GazeProfileSelectionPolicy.LOCKED.name
                prefs[KEY_LOCKED_PROFILE_ID] = profile.id
            }
        }
    }

    override suspend fun renameProfile(
        profileId: String,
        newLabel: String,
    ) {
        val trimmed = newLabel.trim()
        if (trimmed.isEmpty()) return
        dataStore.edit { prefs ->
            val current = GazeProfileCodec.decode(prefs[KEY_PROFILES]).profiles
            val updated =
                current.map { profile ->
                    if (profile.id == profileId) {
                        profile.copy(label = trimmed, updatedAtEpochMs = System.currentTimeMillis())
                    } else {
                        profile
                    }
                }
            prefs[KEY_PROFILES] = GazeProfileCodec.encode(updated)
        }
    }

    override suspend fun deleteProfile(profileId: String) {
        dataStore.edit { prefs ->
            val current = GazeProfileCodec.decode(prefs[KEY_PROFILES]).profiles
            val updated = current.filterNot { it.id == profileId }
            prefs[KEY_PROFILES] = GazeProfileCodec.encode(updated)
            if (prefs[KEY_LOCKED_PROFILE_ID] == profileId) {
                prefs.remove(KEY_LOCKED_PROFILE_ID)
            }
        }
    }

    override suspend fun setSelectionPolicy(
        policy: GazeProfileSelectionPolicy,
        lockedProfileId: String?,
    ) {
        dataStore.edit { prefs ->
            prefs[KEY_POLICY] = policy.name
            if (policy == GazeProfileSelectionPolicy.LOCKED && !lockedProfileId.isNullOrBlank()) {
                prefs[KEY_LOCKED_PROFILE_ID] = lockedProfileId
            } else if (policy == GazeProfileSelectionPolicy.AUTO) {
                prefs.remove(KEY_LOCKED_PROFILE_ID)
            } else {
                prefs.remove(KEY_LOCKED_PROFILE_ID)
            }
        }
    }

    override suspend fun clearAll() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_PROFILES)
            prefs.remove(KEY_POLICY)
            prefs.remove(KEY_LOCKED_PROFILE_ID)
        }
    }

    private fun decodeState(prefs: Preferences): GazeProfileStoreState {
        val decoded = GazeProfileCodec.decode(prefs[KEY_PROFILES])
        val policy =
            prefs[KEY_POLICY]
                ?.let { raw -> GazeProfileSelectionPolicy.entries.firstOrNull { it.name == raw } }
                ?: GazeProfileSelectionPolicy.LOCKED
        val storedLockedId = prefs[KEY_LOCKED_PROFILE_ID]?.takeIf { it.isNotBlank() }
        val validLockedId = storedLockedId?.takeIf { id -> decoded.profiles.any { it.id == id } }
        return GazeProfileStoreState(
            profiles = decoded.profiles,
            policy = policy,
            lockedProfileId = validLockedId,
            corruptedRecordCount = decoded.corruptedCount,
        )
    }

    companion object {
        internal val KEY_PROFILES = stringPreferencesKey("gaze_profiles_v1")
        internal val KEY_POLICY = stringPreferencesKey("gaze_profile_policy")
        internal val KEY_LOCKED_PROFILE_ID = stringPreferencesKey("gaze_locked_profile_id")
        private const val DATASTORE_FILE_NAME = "gaze_profiles.preferences_pb"

        @Volatile
        private var appScopedStore: DataStore<Preferences>? = null

        private fun createDeviceLocalDataStore(context: Context): DataStore<Preferences> =
            appScopedStore ?: synchronized(this) {
                appScopedStore ?: PreferenceDataStoreFactory
                    .create(
                        produceFile = {
                            val dir = context.noBackupFilesDir ?: context.filesDir
                            File(dir, DATASTORE_FILE_NAME)
                        },
                    ).also { appScopedStore = it }
            }
    }
}
