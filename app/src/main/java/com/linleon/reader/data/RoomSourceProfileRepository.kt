package com.linleon.reader.data

import com.linleon.reader.core.database.dao.SourceProfileDao
import com.linleon.reader.core.database.entity.SourceProfileEntity
import com.linleon.reader.core.network.crypto.CredentialVault
import com.linleon.reader.model.SourceProfile
import com.linleon.reader.model.SourceProfileRepository
import com.linleon.reader.model.SourceType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Persists source profile metadata in Room while keeping passwords encrypted in Android Keystore. */
class RoomSourceProfileRepository(
    private val dao: SourceProfileDao,
    private val credentialVault: CredentialVault,
) : SourceProfileRepository {
    override fun observeProfiles(): Flow<List<SourceProfile>> = dao.observeProfiles().map { list -> list.map { it.toDomain() } }

    override suspend fun getProfile(profileId: String): SourceProfile? = dao.getProfile(profileId)?.toDomain()

    override suspend fun saveProfile(
        profile: SourceProfile,
        password: String?,
    ) {
        val hasSecret =
            if (password != null) {
                if (password.isEmpty()) {
                    credentialVault.deleteSecret(profile.id)
                    false
                } else {
                    credentialVault.saveSecret(profile.id, password)
                    true
                }
            } else {
                credentialVault.getSecret(profile.id) != null
            }
        dao.upsertProfile(profile.copy(hasStoredPassword = hasSecret).toEntity())
    }

    override suspend fun deleteProfile(profileId: String) {
        credentialVault.deleteSecret(profileId)
        dao.deleteProfile(profileId)
    }

    override suspend fun getDecryptedPassword(profileId: String): String? = credentialVault.getSecret(profileId)
}

private fun SourceProfileEntity.toDomain(): SourceProfile =
    SourceProfile(
        id = id,
        name = name,
        type = SourceType.valueOf(type),
        hostOrUrl = hostOrUrl,
        shareName = shareName,
        basePath = basePath,
        username = username,
        domain = domain,
        hasStoredPassword = hasStoredPassword,
        createdAtEpochMs = createdAtEpochMs,
    )

private fun SourceProfile.toEntity(): SourceProfileEntity =
    SourceProfileEntity(
        id = id,
        name = name,
        type = type.name,
        hostOrUrl = hostOrUrl,
        shareName = shareName,
        basePath = basePath,
        username = username,
        domain = domain,
        hasStoredPassword = hasStoredPassword,
        createdAtEpochMs = createdAtEpochMs,
    )
