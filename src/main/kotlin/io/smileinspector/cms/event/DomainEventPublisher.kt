package io.smileinspector.cms.event

import io.micronaut.context.event.ApplicationEventPublisher
import io.smileinspector.cms.client.dto.UserDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.helper.FormatUtils.formatUserName
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.util.UUID

@Singleton
class DomainEventPublisher(
    private val eventPublisher: ApplicationEventPublisher<DomainEvent>,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    fun caseCreated(case: Case) =
        publish(case, DomainEventTypes.CASE_CREATED, CaseData(case.code))

    fun caseFilesChanged(case: Case) =
        publish(case, DomainEventTypes.CASE_FILES_CHANGED, CaseData(case.code))

    fun caseStatusChanged(case: Case, fromStatus: String?, toStatus: String) =
        publish(case, DomainEventTypes.CASE_STATUS_CHANGED, CaseStatusChangedData(case.code, fromStatus, toStatus))

    fun caseLocked(case: Case, userUid: UUID) =
        publish(case, DomainEventTypes.CASE_LOCKED, CaseLockData(case.code, userUid))

    fun caseUnlocked(case: Case, userUid: UUID) =
        publish(case, DomainEventTypes.CASE_UNLOCKED, CaseLockData(case.code, userUid))

    fun revisionApproved(case: Case, revisionUid: String, initiator: UserDto) =
        publish(
            case,
            DomainEventTypes.REVISION_APPROVED,
            RevisionApprovedData(case.code, revisionUid, formatUserName(initiator), initiator.uid),
        )

    fun revisionRejected(case: Case, revisionUid: String, initiator: UserDto, comment: String?) =
        publish(
            case,
            DomainEventTypes.REVISION_REJECTED,
            RevisionRejectedData(case.code, revisionUid, formatUserName(initiator), initiator.uid, comment),
        )

    private fun publish(case: Case, detailType: String, data: DomainEventData) {
        val accountUid = case.accountUid
        if (accountUid == null) {
            logger.warn("Skipping $detailType event for case ${case.code} without accountUid")
            return
        }
        eventPublisher.publishEvent(DomainEvent(detailType, accountUid, data))
    }
}
