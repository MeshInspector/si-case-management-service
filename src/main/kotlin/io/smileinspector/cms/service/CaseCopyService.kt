package io.smileinspector.cms.service

import io.micronaut.data.model.Pageable
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseComment
import io.smileinspector.cms.entity.CaseFile
import io.smileinspector.cms.entity.CaseFileStatus
import io.smileinspector.cms.event.DomainEventPublisher
import io.smileinspector.cms.exceptions.ObjectNotFoundException
import io.smileinspector.cms.repository.CaseCommentRepository
import io.smileinspector.cms.repository.CaseFileRepository
import io.smileinspector.cms.repository.CaseHistoryRepository
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.repository.CommentTagRepository
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime
import java.util.UUID
import kotlin.jvm.optionals.getOrNull

@Singleton
open class CaseCopyService(
    private val caseRepository: CaseRepository,
    private val accessControlService: AccessControlService,
    private val history: CaseHistoryService,
    private val caseFileRepository: CaseFileRepository,
    private val caseCommentRepository: CaseCommentRepository,
    private val commentTagRepository: CommentTagRepository,
    private val caseHistoryRepository: CaseHistoryRepository,
    private val storageService: StorageService,
    private val caseService: CaseService,
    private val domainEvents: DomainEventPublisher,
    private val caseTagService: CaseTagService,
    private val caseRegionService: CaseRegionService,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @Transactional
    open suspend fun copyToAnotherAccount(code: String, targetAccountUid: UUID): Case {
        val sourceCase = caseRepository.findOneByCode(code).getOrNull() ?: throw ObjectNotFoundException("Case with code $code not found")

        // Additional check in case we decide to allow simple users to copy cases within the same account in the future
        if (!accessControlService.canViewCase(sourceCase) || !accessControlService.canCreateCaseForAccount(targetAccountUid)) {
            logger.warn("User attempted to copy a case they do not have permission to access. Case code: ${sourceCase.code}, target account: $targetAccountUid")
            throw IllegalAccessException("Insufficient permissions to copy case ${sourceCase.code} to account $targetAccountUid")
        }

        val newCode = caseService.generateCaseCode()

        val now = OffsetDateTime.now()
        val newCase = sourceCase.copy(
            id = 0,
            code = newCode,
            accountUid = targetAccountUid,
            createdAt = now,
            updatedAt = now,
            isLocked = false,
            lockedByUid = null,
            lockedAt = null,
            isSyncing = false,
            syncStartedByUid = null,
            syncStartedAt = null,
            isChargeable = true,
            files = emptyList(),
            comments = emptyList(),
        )

        val savedCase = caseRepository.save(newCase)

        caseTagService.copyTags(sourceCase, savedCase, caseRegionService.regionForNewCase(targetAccountUid, null))

        copyFiles(sourceCase, savedCase, now)

        copyComments(sourceCase, savedCase, now)

        copyHistory(sourceCase, savedCase)

        history.logCaseCreated(savedCase)
        domainEvents.caseCreated(savedCase)

        logger.info("Case ${sourceCase.code} was successfully copied to ${savedCase.code} in account $targetAccountUid")

        return savedCase
    }

    private suspend fun copyFiles(sourceCase: Case, targetCase: Case, now: OffsetDateTime) {
        val sourceFiles = caseFileRepository.findAllByCaseId(sourceCase.id)
        for (sourceFile in sourceFiles) {

            val sourceFileKey = sourceFile.key
            val targetFileKey = sourceFileKey.replace(sourceCase.code, targetCase.code)

            val newFile = sourceFile.copy(
                id = 0,
                uid = UUID.randomUUID(),
                case = targetCase,
                createdAt = now,
                updatedAt = now,
                key = targetFileKey
            )
            caseFileRepository.save(newFile)

            try {
                val sourceObjectKey = CaseFile.getRemotePath(sourceCase, sourceFileKey)
                val targetObjectKey = CaseFile.getRemotePath(targetCase, targetFileKey)
                storageService.copyFile(
                    sourceCase, sourceObjectKey,
                    targetCase, targetObjectKey,
                )
            } catch (e: Exception) {
                if (sourceFile.status == CaseFileStatus.UPLOADED) { // skip for PENDING and REUPLOAD files, fail on UPLOADED
                    logger.error("Failed to copy file in S3: $sourceFile from ${sourceCase.code} to ${targetCase.code}, error: ${e.message}", e)
                    throw e
                }
                logger.warn("Failed to copy file in S3 (probably due to PENDING or REUPLOAD status): ${sourceFile.key} from ${sourceCase.code} to ${targetCase.code}, error: ${e.message}", e)
            }
        }
    }

    private suspend fun copyComments(sourceCase: Case, targetCase: Case, now: OffsetDateTime) {
        val sourceComments = caseCommentRepository.findAllByCaseCode(sourceCase.code, Pageable.UNPAGED)
        for (sourceComment in sourceComments.content) {
            val newComment = sourceComment.copy(
                id = 0,
                uid = UUID.randomUUID(),
                case = targetCase,
                createdAt = now,
                commentTags = emptyList(),
            )
            val savedComment = caseCommentRepository.save(newComment)
            copyTags(sourceComment, savedComment, now)
        }
    }

    private suspend fun copyHistory(sourceCase: Case, targetCase: Case) {
        val sourceHistory = caseHistoryRepository.findAllByCaseCode(sourceCase.code, Pageable.UNPAGED)
        for (sourceEvent in sourceHistory.content) {
            val newEvent = sourceEvent.copy(
                id = 0,
                uid = UUID.randomUUID(),
                case = targetCase,
            )
            caseHistoryRepository.save(newEvent)
        }
    }

    private suspend fun copyTags(sourceComment: CaseComment, targetComment: CaseComment, now: OffsetDateTime) {
        for (sourceTag in sourceComment.commentTags) {
            val newTag = sourceTag.copy(
                id = 0,
                uid = UUID.randomUUID(),
                commentId = targetComment.id,
                createdAt = now,
                updatedAt = now,
            )
            commentTagRepository.save(newTag)
        }
    }
}
