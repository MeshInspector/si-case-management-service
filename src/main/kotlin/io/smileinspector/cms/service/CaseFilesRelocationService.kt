package io.smileinspector.cms.service

import io.smileinspector.cms.client.PatientViewerApiClient
import io.smileinspector.cms.client.UsersApiClient
import io.smileinspector.cms.client.dto.DeleteRelocatedPatientViewerFilesRequestDto
import io.smileinspector.cms.client.dto.RelocatePatientViewerFilesRequestDto
import io.smileinspector.cms.client.dto.UserDto
import io.smileinspector.cms.dto.LockStateDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseFile
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime
import java.util.UUID

@Singleton
open class CaseFilesRelocationService(
    private val state: CaseFilesRelocationStateService,
    private val storageService: StorageService,
    private val caseRegionService: CaseRegionService,
    private val accessControlService: AccessControlService,
    private val userSecurityContext: UserSecurityContext,
    private val backgroundTaskManager: BackgroundTaskManager,
    private val usersApiClient: UsersApiClient,
    private val patientViewerApiClient: PatientViewerApiClient,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    open suspend fun move(case: Case, targetRegion: String): LockStateDto {
        val accountUid = userSecurityContext.getAccountUid()
        if (case.accountUid != accountUid) {
            throw IllegalAccessException("Case ${case.code} does not belong to the current account")
        }
        return relocate(case, accountUid, targetRegion, CaseFilesRelocation.MOVE)
    }

    open suspend fun copy(case: Case, accountUid: UUID, targetRegion: String): LockStateDto {
        if (!userSecurityContext.hasRootPermission()) {
            throw IllegalAccessException("Only root admins can copy files of case ${case.code} to another region")
        }
        require(case.accountUid == accountUid) { "Case ${case.code} does not belong to account $accountUid" }
        return relocate(case, accountUid, targetRegion, CaseFilesRelocation.COPY)
    }

    private suspend fun relocate(
        case: Case,
        accountUid: UUID,
        targetRegion: String,
        relocation: CaseFilesRelocation,
    ): LockStateDto {
        if (!accessControlService.canEditCase(case)) {
            throw IllegalAccessException("Insufficient permissions to relocate files of case ${case.code}")
        }
        caseRegionService.checkRegionAvailable(accountUid, targetRegion)
        val sourceRegion = storageService.regionOf(case)
        require(sourceRegion != targetRegion) { "Files of case ${case.code} are already stored in region '$targetRegion'" }

        val actor = usersApiClient.getCurrentUser()
        val bearer = userSecurityContext.getBearerToken()
        val files = state.lock(case, actor.uid)
        logger.info("Started {} of {} files of case {} from region {} to {}", relocation, files.size, case.code, sourceRegion, targetRegion)

        backgroundTaskManager.runBackground {
            transfer(case, actor, bearer, files, sourceRegion, targetRegion, relocation)
        }

        val lockedCase = case.copy(isSyncing = true, syncStartedByUid = actor.uid, syncStartedAt = OffsetDateTime.now())
        return accessControlService.getLockState(lockedCase)
    }

    private suspend fun transfer(
        case: Case,
        actor: UserDto,
        bearer: String?,
        files: List<CaseFile>,
        sourceRegion: String?,
        targetRegion: String,
        relocation: CaseFilesRelocation,
    ) {
        val keys = files.map { it.getRemotePath() }
        val copiedKeys = mutableListOf<String>()
        try {
            val relocatedShares = patientViewerApiClient.relocateFiles(
                bearer,
                case.code,
                RelocatePatientViewerFilesRequestDto(sourceRegion, targetRegion),
            )
            logger.info("Relocated {} patient viewer files of {} shares of case {}", relocatedShares.fileCount, relocatedShares.tokenIds.size, case.code)
            val sameStore = storageService.isSameStore(sourceRegion, targetRegion)
            if (!sameStore) {
                for (key in keys) {
                    storageService.copyFile(sourceRegion, key, targetRegion, key)
                    copiedKeys += key
                }
            }
            state.switchRegion(case, actor, files, sourceRegion, targetRegion, relocation)
            logger.info("Switched case {} from region {} to {}", case.code, sourceRegion, targetRegion)

            if (relocation == CaseFilesRelocation.MOVE) {
                if (!sameStore) deleteQuietly(case, sourceRegion, keys)
                deletePatientViewerFilesQuietly(case, bearer, sourceRegion, relocatedShares.tokenIds)
            }
        } catch (e: Exception) {
            logger.error("Failed {} of files of case {} from region {} to {}", relocation, case.code, sourceRegion, targetRegion, e)
            deleteQuietly(case, targetRegion, copiedKeys)
            recordFailureQuietly(case, actor, sourceRegion, targetRegion, relocation)
        } finally {
            state.unlock(case, actor.uid)
        }
    }

    private suspend fun deletePatientViewerFilesQuietly(case: Case, bearer: String?, region: String?, tokenIds: List<String>) {
        if (tokenIds.isEmpty()) return
        try {
            patientViewerApiClient.deleteRelocatedFiles(bearer, case.code, DeleteRelocatedPatientViewerFilesRequestDto(region, tokenIds))
        } catch (e: Exception) {
            logger.error("Failed to delete patient viewer files of {} shares of case {} in region {}", tokenIds.size, case.code, region, e)
        }
    }

    private suspend fun deleteQuietly(case: Case, region: String?, keys: List<String>) {
        try {
            storageService.deleteFiles(region, keys)
        } catch (e: Exception) {
            logger.error("Failed to delete {} files of case {} in region {}, scheduling deletion", keys.size, case.code, region, e)
            scheduleDeletionQuietly(case, region, keys)
        }
    }

    private suspend fun scheduleDeletionQuietly(case: Case, region: String?, keys: List<String>) {
        if (region == null) {
            logger.error("Cannot schedule deletion of {} files of case {} without a region", keys.size, case.code)
            return
        }
        try {
            state.scheduleDeletion(case, region, keys)
        } catch (e: Exception) {
            logger.error("Failed to schedule deletion of {} files of case {} in region {}", keys.size, case.code, region, e)
        }
    }

    private suspend fun recordFailureQuietly(
        case: Case,
        actor: UserDto,
        sourceRegion: String?,
        targetRegion: String,
        relocation: CaseFilesRelocation,
    ) {
        try {
            state.recordFailure(case, actor, sourceRegion, targetRegion, relocation)
        } catch (e: Exception) {
            logger.error("Failed to record the failed {} of files of case {} in history", relocation, case.code, e)
        }
    }
}
