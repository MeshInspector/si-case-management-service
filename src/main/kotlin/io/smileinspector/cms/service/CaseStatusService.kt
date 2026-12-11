package io.smileinspector.cms.service

import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.cms.dto.CaseApprovalStatusDto
import io.smileinspector.cms.dto.CaseStatusDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.event.DomainEventPublisher
import io.smileinspector.cms.exceptions.CaseLockedException
import io.smileinspector.cms.exceptions.ObjectNotFoundException
import io.smileinspector.cms.repository.CaseRepository
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime

@Singleton
open class CaseStatusService(
    private val caseRepository: CaseRepository,
    private val accessControlService: AccessControlService,
    private val history: CaseHistoryService,
    private val domainEvents: DomainEventPublisher,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @Transactional
    open suspend fun updateStatus(code: String, dto: CaseStatusDto): Case {
        val case = getCaseIfUnlocked(code)

        history.logCaseStatusChanged(
            case = case,
            fromStatus = case.status ?: "Unknown",
            toStatus = dto.status
        )

        val updatedCase = case.copy(status = dto.status, updatedAt = OffsetDateTime.now())
        caseRepository.update(updatedCase)

        if (case.status != dto.status) {
            domainEvents.caseStatusChanged(updatedCase, fromStatus = case.status, toStatus = dto.status)
        }

        return updatedCase
    }

    @Transactional
    open suspend fun updateApprovalStatus(code: String, dto: CaseApprovalStatusDto): Case {
        val case = getCaseIfUnlocked(code)

        history.logCaseApprovalStatusChanged(
            case = case,
            fromApprovalStatus = case.approvalStatus ?: "Unknown",
            toApprovalStatus = dto.approvalStatus
        )

        val updatedCase = case.copy(approvalStatus = dto.approvalStatus, updatedAt = OffsetDateTime.now())
        caseRepository.update(updatedCase)

        return updatedCase
    }

    suspend fun getCaseIfUnlocked(code: String): Case {
        val case = caseRepository.findOneByCode(code).orElseThrow {
            ObjectNotFoundException("Case with code $code not found")
        }

        val lockState = accessControlService.getLockState(case)
        if (!lockState.canBeModified) {
            throw CaseLockedException(
                case.code, "Case ${case.code} cannot be modified due to its current lock or sync state"
            )
        }

        if (!accessControlService.canEditCase(case)) {
            logger.warn("User attempted to update status for a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to update status for case ${case.code}")
        }

        return case
    }
}