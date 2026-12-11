package io.smileinspector.cms.service

import io.micronaut.serde.ObjectMapper
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.cms.client.UsersApiClient
import io.smileinspector.cms.dto.CasePatientShareRequestDto
import io.smileinspector.cms.dto.CaseRevisionDto
import io.smileinspector.cms.dto.CaseRevisionListResponse
import io.smileinspector.cms.dto.CaseRevisionRejectRequestDto
import io.smileinspector.cms.dto.CaseRevisionRequestDto
import io.smileinspector.cms.dto.CaseSummaryInfo
import io.smileinspector.cms.dto.CaseSummaryRevision
import io.smileinspector.cms.dto.PatientSharedLinkListResponse
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseFile
import io.smileinspector.cms.event.DomainEventPublisher
import io.smileinspector.cms.exceptions.ObjectNotFoundException
import io.smileinspector.cms.repository.CaseFileRepository
import io.smileinspector.cms.repository.CaseRepository
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory

@Singleton
open class CaseRevisionService(
    private val caseRepository: CaseRepository,
    private val caseFileRepository: CaseFileRepository,
    private val accessControlService: AccessControlService,
    private val history: CaseHistoryService,
    private val storageService: StorageService,
    private val objectMapper: ObjectMapper,
    private val domainEvents: DomainEventPublisher,
    private val patientViewerLinkService: PatientViewerLinkService,
    private val usersApiClient: UsersApiClient,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @Transactional
    open suspend fun rejectRevision(caseCode: String, request: CaseRevisionRejectRequestDto) {
        val case = getCase(caseCode)
        val user = usersApiClient.getCurrentUser()
        val comment = request.comment?.takeIf { it.isNotBlank() }
        history.logRevisionRejected(
            case = case,
            revisionUid = request.revisionUid,
            revisionName = request.revisionName,
            comment = comment,
            actor = user,
        )
        domainEvents.revisionRejected(case, request.revisionUid, initiator = user, comment = comment)
    }

    @Transactional
    open suspend fun approveRevision(caseCode: String, request: CaseRevisionRequestDto) {
        val case = getCase(caseCode)
        val user = usersApiClient.getCurrentUser()
        history.logRevisionApproved(
            case = case,
            revisionUid = request.revisionUid,
            revisionName = request.revisionName,
            actor = user,
        )
        domainEvents.revisionApproved(case, request.revisionUid, initiator = user)
    }

    @Transactional
    open suspend fun sharePatientLink(caseCode: String, request: CasePatientShareRequestDto) {
        val case = getCase(caseCode)
        history.logPatientLinkShared(case, request)
    }

    @Transactional
    open suspend fun findPatientSharedLinks(caseCode: String): PatientSharedLinkListResponse {
        val case = caseRepository.findOneByCode(caseCode).orElseThrow {
            ObjectNotFoundException("Case with code $caseCode not found")
        }
        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to read patient links for a case they do not have permission to access. Case code: $caseCode")
            throw IllegalAccessException("Insufficient permissions to read patient links for case $caseCode")
        }
        return PatientSharedLinkListResponse(history.findPatientSharedLinks(caseCode, patientViewerLinkService.linkBuilderFor(case)))
    }

    open suspend fun findRevisions(caseCode: String): CaseRevisionListResponse {
        val case = caseRepository.findOneByCode(caseCode).orElseThrow {
            ObjectNotFoundException("Case with code $caseCode not found")
        }
        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to read revisions of a case they do not have permission to access. Case code: $caseCode")
            throw IllegalAccessException("Insufficient permissions to read revisions of case $caseCode")
        }
        val summaryKey = "case_summary_info_${case.code}.json"
        val files = caseFileRepository.findUploadedRevisionSummaries(case.id, summaryKey)
        val summaryFile = files.find { it.key == summaryKey }
        val statusesFile = files.firstOrNull { it.key != summaryKey }
            ?.takeIf { summaryFile == null || it.updatedAt.isAfter(summaryFile.updatedAt) }

        val revisions = summaryFile?.let { readRevisions(case, it.key) }.orEmpty()
        val statuses = statusesFile?.let { readRevisions(case, it.key) }.orEmpty()
        return CaseRevisionListResponse(applyStatuses(revisions, statuses))
    }

    private suspend fun readRevisions(case: Case, key: String): List<CaseSummaryRevision> =
        storageService.readFileOrNull(case, CaseFile.getRemotePath(case, key))
            ?.let { objectMapper.readValue(it, CaseSummaryInfo::class.java) }
            ?.revisions
            ?.filter { !it.uid.isNullOrBlank() }
            .orEmpty()

    private fun applyStatuses(
        revisions: List<CaseSummaryRevision>,
        statuses: List<CaseSummaryRevision>,
    ): List<CaseRevisionDto> {
        val statusByUid = statuses.associateBy { it.uid }
        val knownUids = revisions.map { it.uid }.toSet()
        val mainUid = statuses.find { it.main && it.uid in knownUids }?.uid
            ?: revisions.find { it.main }?.uid
        return revisions.mapNotNull { revision ->
            revision.uid?.let { uid ->
                CaseRevisionDto(
                    revisionUid = uid,
                    revisionName = revision.name,
                    revisionParentName = revision.parent?.takeIf { it.isNotBlank() },
                    status = statusByUid[uid]?.status ?: revision.status,
                    isMain = uid == mainUid,
                )
            }
        }
    }

    private suspend fun getCase(caseCode: String): Case {
        val case = caseRepository.findOneByCode(caseCode).orElseThrow {
            ObjectNotFoundException("Case with code $caseCode not found")
        }

        if (!accessControlService.canEditCase(case)) {
            logger.warn("User attempted to modify revisions of a case they do not have permission to edit. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to modify revisions of case ${case.code}")
        }

        return case
    }
}
