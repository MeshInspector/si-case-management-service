package io.smileinspector.cms.service

import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.cms.client.dto.UserDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseFile
import io.smileinspector.cms.entity.CaseFileStatus
import io.smileinspector.cms.entity.CaseTag
import io.smileinspector.cms.entity.PendingS3Deletion
import io.smileinspector.cms.exceptions.CaseLockedException
import io.smileinspector.cms.repository.CaseFileRepository
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.repository.CaseTagRepository
import io.smileinspector.cms.repository.PendingS3DeletionRepository
import jakarta.inject.Singleton
import kotlinx.coroutines.flow.toList
import java.time.OffsetDateTime
import java.util.UUID

@Singleton
open class CaseFilesRelocationStateService(
    private val caseRepository: CaseRepository,
    private val caseFileRepository: CaseFileRepository,
    private val caseTagRepository: CaseTagRepository,
    private val history: CaseHistoryService,
    private val pendingS3DeletionRepository: PendingS3DeletionRepository,
) {

    @Transactional
    open suspend fun lock(case: Case, userUid: UUID): List<CaseFile> {
        if (caseRepository.startSyncIfUnlocked(case.id, userUid, OffsetDateTime.now()) == 0L) {
            throw CaseLockedException(case.code, "Case ${case.code} is locked or being synchronized")
        }
        val files = caseFileRepository.findAllByCaseId(case.id)
        if (files.any { it.status != CaseFileStatus.UPLOADED }) {
            throw CaseLockedException(case.code, "Case ${case.code} has files that are still being uploaded")
        }
        return files
    }

    @Transactional
    open suspend fun switchRegion(
        case: Case,
        actor: UserDto,
        relocatedFiles: List<CaseFile>,
        sourceRegion: String?,
        targetRegion: String,
        relocation: CaseFilesRelocation,
    ) {
        val current = caseRepository.findById(case.id)
        check(current != null && current.isSyncing && current.syncStartedByUid == actor.uid) {
            "Synchronization lock of case ${case.code} was released during the files relocation"
        }
        check(fileVersions(caseFileRepository.findAllByCaseId(case.id)) == fileVersions(relocatedFiles)) {
            "Files of case ${case.code} changed during the files relocation"
        }

        val regionTag = caseTagRepository.findByCaseIdAndNameText(case.id, CaseTag.REGION)
        if (regionTag == null) {
            caseTagRepository.save(
                CaseTag(caseId = case.id, nameText = CaseTag.REGION, valueText = targetRegion, createdByUid = actor.uid)
            )
        } else {
            regionTag.valueText = targetRegion
            regionTag.updatedAt = OffsetDateTime.now()
            caseTagRepository.update(regionTag)
        }

        logRelocation(case, actor, sourceRegion, targetRegion, relocation, COMPLETED)
    }

    @Transactional
    open suspend fun recordFailure(
        case: Case,
        actor: UserDto,
        sourceRegion: String?,
        targetRegion: String,
        relocation: CaseFilesRelocation,
    ) {
        logRelocation(case, actor, sourceRegion, targetRegion, relocation, FAILED)
    }

    @Transactional
    open suspend fun scheduleDeletion(case: Case, region: String, keys: List<String>) {
        pendingS3DeletionRepository.saveAll(
            keys.map { PendingS3Deletion(s3Key = it, accountUid = case.accountUid, region = region) }
        ).toList()
    }

    private suspend fun logRelocation(
        case: Case,
        actor: UserDto,
        sourceRegion: String?,
        targetRegion: String,
        relocation: CaseFilesRelocation,
        status: String,
    ) = history.logCaseUpdatedBy(
        case,
        mutableMapOf(
            "region" to targetRegion,
            "previousRegion" to sourceRegion,
            "filesRelocation" to relocation.name,
            "filesRelocationStatus" to status,
        ),
        actor,
    )

    @Transactional
    open suspend fun unlock(case: Case, userUid: UUID) {
        caseRepository.stopSyncStartedBy(case.id, userUid)
    }

    private fun fileVersions(files: List<CaseFile>) = files.associate { it.key to (it.status to it.updatedAt) }

    companion object {
        private const val COMPLETED = "COMPLETED"
        private const val FAILED = "FAILED"
    }
}

enum class CaseFilesRelocation { MOVE, COPY }
