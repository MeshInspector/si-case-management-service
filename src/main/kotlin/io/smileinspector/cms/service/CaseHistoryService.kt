package io.smileinspector.cms.service

import io.micronaut.data.model.Page
import io.micronaut.data.model.Pageable
import io.micronaut.data.model.Sort
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.cms.client.UsersApiClient
import io.smileinspector.cms.client.dto.UserDto
import io.smileinspector.cms.client.dto.UserUidsRequestDto
import io.smileinspector.cms.dto.CasePatientShareRequestDto
import io.smileinspector.cms.dto.CaseTagResponseDto
import io.smileinspector.cms.dto.CommentTagResponseDto
import io.smileinspector.cms.dto.CaseHistoryItemDto
import io.smileinspector.cms.dto.PaginatedHistoryListResponse
import io.smileinspector.cms.dto.PatientSharedLinkDto
import io.smileinspector.cms.dto.WorkflowJobEvent
import io.smileinspector.cms.dto.WorkflowJobEventRequestDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseComment
import io.smileinspector.cms.entity.CaseEventType
import io.smileinspector.cms.entity.CaseFile
import io.smileinspector.cms.entity.CaseFileStatus
import io.smileinspector.cms.entity.CaseHistory
import io.smileinspector.cms.exceptions.ObjectNotFoundException
import io.smileinspector.cms.helper.FormatUtils.formatUserName
import io.smileinspector.cms.repository.CaseHistoryRepository
import io.smileinspector.cms.repository.CaseRepository
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime
import java.util.UUID

const val LOG_HISTORY_USER_VISIBILITY = "user"
const val LOG_HISTORY_USER_ADMIN = "admin"
const val LOG_HISTORY_USER_INTERNAL = "internal"
const val LOG_HISTORY_USER_ACTOR_TYPE = "user"
const val LOG_HISTORY_SYSTEM_ACTOR_TYPE = "user"

@Singleton
open class CaseHistoryService(
    private val caseHistoryRepository: CaseHistoryRepository,
    private val accessControlService: AccessControlService,
    private val caseRepository: CaseRepository,
    private val usersApiClient: UsersApiClient,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    private suspend fun log(
        case: Case,
        eventType: CaseEventType,
        payload: MutableMap<String, Any?>,
        actorType: String = "user",
        visibility: String = LOG_HISTORY_USER_VISIBILITY,
        schemaVersion: Int = 1,
        actor: UserDto? = null,
    ) {
        val user = actor ?: usersApiClient.getCurrentUser()
        payload["username"] = formatUserName(user)

        val event = CaseHistory(
            case = case,
            actorUid = user.uid,
            actorType = actorType,
            eventType = eventType,
            payload = payload,
            visibility = visibility,
            schemaVersion = schemaVersion
        )
        caseHistoryRepository.save(event)
    }

    @Transactional
    open suspend fun findAllByCaseCode(
        caseCode: String,
        actorUid: UUID?,
        eventType: CaseEventType?,
        pageable: Pageable,
        searchTerm: String?
    ): PaginatedHistoryListResponse {
        val case = caseRepository.findOneByCode(caseCode).orElseThrow {
            ObjectNotFoundException("Case with code $caseCode not found")
        }
        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to view history for a case they do not have permission to access. Case code: $caseCode")
            throw IllegalAccessException("Insufficient permissions to read comments for case $caseCode")
        }

        val effectivePageable = getEffectivePageable(pageable)
        val caseLogsPage = if (accessControlService.hasRootPermission()) {
            caseHistoryRepository.searchCaseLogHistoryAll(
                caseCode,
                actorUid,
                eventType,
                effectivePageable,
                searchTerm
            )
        } else {
            caseHistoryRepository.searchCaseLogHistoryVisibilityRestricted(
                caseCode,
                actorUid,
                eventType,
                effectivePageable,
                LOG_HISTORY_USER_VISIBILITY,
                searchTerm
            )
        }

        if (caseLogsPage.isEmpty) {
            return PaginatedHistoryListResponse.from(
                historyItems = emptyList(),
                Page.of<CaseHistoryItemDto>(emptyList(), Pageable.unpaged(), 0L)
            )
        }
        val userUids = caseLogsPage.toList().mapNotNull { it.actorUid }.distinct()

        val usersByUid: Map<UUID, UserDto> = if (userUids.isEmpty()) {
            emptyMap()
        } else {
            val usersResponse = usersApiClient.getUsersByUids(
                UserUidsRequestDto(userUids)
            )
            usersResponse.items.associateBy { it.uid }
        }

        return PaginatedHistoryListResponse.from(
            historyItems = caseLogsPage.toList().map {
                CaseHistoryItemDto.from(it, usersByUid[it.actorUid])
            },
            caseLogsPage
        )
    }

    fun getEffectivePageable(pageable: Pageable): Pageable {
        return Pageable.from(
            pageable.number,
            pageable.size,
            Sort.of(
                pageable.sort.orderBy.firstOrNull()
                    ?.takeIf { it.property == "createdAt" }
                    ?.let { Sort.Order("created_at", it.direction, it.isIgnoreCase) }
                    ?: Sort.Order.desc("created_at")
            )
        )
    }

    open suspend fun logCaseUnlock(case: Case) = log(
        case = case,
        eventType = CaseEventType.CASE_UNLOCKED,
        payload = mutableMapOf()
    )

    open suspend fun logCaseLock(case: Case) = log(
        case = case,
        eventType = CaseEventType.CASE_LOCKED,
        payload = mutableMapOf()
    )

    open suspend fun logCaseStatusChanged(case: Case, fromStatus: String, toStatus: String) = log(
        case = case,
        eventType = CaseEventType.STATUS_CHANGED,
        payload = mutableMapOf(
            "fromStatus" to fromStatus,
            "toStatus" to toStatus
        )
    )

    open suspend fun logCaseApprovalStatusChanged(case: Case, fromApprovalStatus: String, toApprovalStatus: String) = log(
        case = case,
        eventType = CaseEventType.APPROVAL_STATUS_CHANGED,
        payload = mutableMapOf(
            "fromApprovalStatus" to fromApprovalStatus,
            "toApprovalStatus" to toApprovalStatus
        )
    )

    open suspend fun logCaseCreated(case: Case) = log(
        case = case,
        eventType = CaseEventType.CASE_CREATED,
        payload = mutableMapOf(
            "caseName" to case.caseName,
            "caseCode" to case.code
        )
    )

    open suspend fun logCaseUpdated(case: Case, payload: MutableMap<String, Any?>) = log(
        case = case,
        eventType = CaseEventType.CASE_UPDATED,
        payload = payload
    )

    open suspend fun logCaseUpdatedBy(case: Case, payload: MutableMap<String, Any?>, actor: UserDto) = log(
        case = case,
        eventType = CaseEventType.CASE_UPDATED,
        payload = payload,
        actor = actor,
    )

    open suspend fun logCaseUpdatedInternal(case: Case, payload: MutableMap<String, Any?>) = log(
        case = case,
        eventType = CaseEventType.CASE_UPDATED,
        payload = payload,
        visibility = LOG_HISTORY_USER_INTERNAL,
    )

    open suspend fun logFilesUploaded(case: Case, files: List<CaseFile>) {
        files.forEach {
            log(
                case = case,
                eventType = CaseEventType.FILE_UPLOADED,
                payload = mutableMapOf(
                    "fileName" to it.key,
                    "status" to it.status
                )
            )
        }
    }

    open suspend fun logFileDeleted(case: Case, fileKey: String, status: CaseFileStatus) {
        log(
            case = case,
            eventType = CaseEventType.FILE_DELETED,
            payload = mutableMapOf(
                "fileName" to fileKey,
                "status" to status
            )
        )
    }

    open suspend fun findLatestFileDeletions(case: Case, fileKeys: Collection<String>): Map<String, OffsetDateTime> {
        return caseHistoryRepository.findLatestFileDeletions(case.id, fileKeys.toTypedArray())
            .associate { it.fileName to it.deletedAt }
    }

    open suspend fun commentAdded(case: Case, comment: CaseComment) {
        log(
            case = case,
            eventType = CaseEventType.COMMENT_ADDED,
            payload = mutableMapOf(
                "commentUid" to comment.uid,
                "commentContent" to comment.content
            )
        )
    }

    open suspend fun commentRemoved(case: Case, comment: CaseComment) {
        log(
            case = case,
            eventType = CaseEventType.COMMENT_REMOVED,
            payload = mutableMapOf(
                "commentUid" to comment.uid,
                "commentContent" to comment.content
            )
        )
    }

    open suspend fun commentTagsModified(case: Case, commentUid: UUID, commentTags: List<CommentTagResponseDto>) {
        log(
            case = case,
            eventType = CaseEventType.COMMENT_TAGS_MODIFIED,
            payload = mutableMapOf(
                "commentUid" to commentUid,
                "commentTags" to commentTags
            )
        )
    }

    open suspend fun commentTagsRemoved(case: Case, commentUid: UUID, commentTags: List<CommentTagResponseDto>) {
        log(
            case = case,
            eventType = CaseEventType.COMMENT_TAGS_REMOVED,
            payload = mutableMapOf(
                "commentUid" to commentUid,
                "commentTags" to commentTags
            )
        )
    }

    open suspend fun caseTagsModified(case: Case, caseTags: List<CaseTagResponseDto>) {
        log(
            case = case,
            eventType = CaseEventType.CASE_TAGS_MODIFIED,
            payload = mutableMapOf("caseTags" to caseTags)
        )
    }

    open suspend fun caseTagsRemoved(case: Case, caseTags: List<CaseTagResponseDto>) {
        log(
            case = case,
            eventType = CaseEventType.CASE_TAGS_REMOVED,
            payload = mutableMapOf("caseTags" to caseTags)
        )
    }

    open suspend fun logSyncStarted(case: Case) {
        log(
            case = case,
            eventType = CaseEventType.SYNC_STARTED,
            payload = mutableMapOf()
        )
    }

    open suspend fun logSyncCompleted(case: Case) {
        log(
            case = case,
            eventType = CaseEventType.SYNC_COMPLETED,
            payload = mutableMapOf()
        )
    }

    open suspend fun logRevisionRejected(
        case: Case,
        revisionUid: String,
        revisionName: String,
        comment: String?,
        actor: UserDto,
    ) {
        log(
            case = case,
            eventType = CaseEventType.REVISION_REJECTED,
            payload = mutableMapOf(
                "revisionUid" to revisionUid,
                "revisionName" to revisionName,
                "comment" to comment,
            ),
            actor = actor,
        )
    }

    open suspend fun logRevisionApproved(case: Case, revisionUid: String, revisionName: String, actor: UserDto) {
        log(
            case = case,
            eventType = CaseEventType.REVISION_APPROVED,
            payload = mutableMapOf(
                "revisionUid" to revisionUid,
                "revisionName" to revisionName
            ),
            actor = actor,
        )
    }

    open suspend fun logPatientLinkShared(case: Case, request: CasePatientShareRequestDto) = log(
        case = case,
        eventType = CaseEventType.PATIENT_LINK_SHARED,
        payload = mutableMapOf(
            "ref" to request.ref,
            "filePaths" to request.filePaths,
            "revisionUid" to request.revisionUid,
            "revisionName" to request.revisionName,
            "expireAt" to request.expireAt
        )
    )

    open suspend fun findPatientSharedLinks(caseCode: String, viewerLinkUrl: (String) -> String): List<PatientSharedLinkDto> =
        caseHistoryRepository.findPatientSharedLinks(caseCode).mapNotNull { PatientSharedLinkDto.from(it, viewerLinkUrl) }

    open suspend fun getAlreadyExportedCaseTypes(caseCode: String): Set<String> =
        caseHistoryRepository.findAlreadyExportedCaseTypes(caseCode)

    open suspend fun resetExportedCaseHistory(caseCode: String): Int =
        caseHistoryRepository.resetExportedCaseHistory(caseCode)

    open suspend fun logCaseExported(case: Case, caseType: String) = log(
        case = case,
        eventType = CaseEventType.CASE_EXPORTED,
        payload = mutableMapOf(
            "caseType" to caseType
        )
    )

    open suspend fun logCaseDeleted(case: Case) = log(
        case = case,
        eventType = CaseEventType.CASE_DELETED,
        payload = mutableMapOf(),
        visibility = LOG_HISTORY_USER_INTERNAL,
    )

    open suspend fun logCaseMeteredAction(case: Case, eventType: CaseEventType, idempotencyKey: String?) = log(
        case = case,
        eventType = eventType,
        payload = mutableMapOf("idempotencyKey" to idempotencyKey)
    )

    open suspend fun isMeteredActionLogged(case: Case, eventType: CaseEventType, idempotencyKey: String): Boolean =
        caseHistoryRepository.existsByIdempotencyKey(case.id, eventType, idempotencyKey)

    @Transactional
    open suspend fun logWorkflowJobEvent(caseCode: String, request: WorkflowJobEventRequestDto) {
        val case = caseRepository.findOneByCode(caseCode).orElseThrow {
            ObjectNotFoundException("Case with code $caseCode not found")
        }
        if (!accessControlService.canEditCase(case)) {
            throw IllegalAccessException("Insufficient permissions to log a job event on case $caseCode")
        }
        log(
            case = case,
            eventType = when (request.event) {
                WorkflowJobEvent.STARTED -> CaseEventType.AI_JOB_STARTED
                WorkflowJobEvent.FAILED -> CaseEventType.AI_JOB_FAILED
            },
            payload = mutableMapOf(
                "jobType" to request.jobType.name,
                "jobId" to request.jobId.toString(),
                "error" to request.error,
            )
        )
    }
}
