package io.smileinspector.cms.event

import io.micronaut.serde.annotation.Serdeable
import java.util.UUID

sealed interface DomainEventData {
    val caseCode: String
}

@Serdeable
data class CaseData(
    override val caseCode: String,
) : DomainEventData

@Serdeable
data class CaseStatusChangedData(
    override val caseCode: String,
    val fromStatus: String?,
    val toStatus: String,
) : DomainEventData

@Serdeable
data class CaseLockData(
    override val caseCode: String,
    val userUid: UUID,
) : DomainEventData

@Serdeable
data class RevisionApprovedData(
    override val caseCode: String,
    val revisionUid: String,
    val initiatedBy: String,
    val initiatedByUid: UUID,
) : DomainEventData

@Serdeable
data class RevisionRejectedData(
    override val caseCode: String,
    val revisionUid: String,
    val initiatedBy: String,
    val initiatedByUid: UUID,
    val comment: String?,
) : DomainEventData
