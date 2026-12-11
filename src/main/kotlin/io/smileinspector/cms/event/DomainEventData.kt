package io.smileinspector.cms.event

import io.micronaut.serde.annotation.Serdeable
import java.util.UUID

sealed interface DomainEventData

@Serdeable
data class CaseData(
    val caseCode: String,
) : DomainEventData

@Serdeable
data class CaseStatusChangedData(
    val caseCode: String,
    val fromStatus: String?,
    val toStatus: String,
) : DomainEventData

@Serdeable
data class CaseLockData(
    val caseCode: String,
    val userUid: UUID,
) : DomainEventData

@Serdeable
data class RevisionApprovedData(
    val caseCode: String,
    val revisionUid: String,
    val initiatedBy: String,
    val initiatedByUid: UUID,
) : DomainEventData

@Serdeable
data class RevisionRejectedData(
    val caseCode: String,
    val revisionUid: String,
    val initiatedBy: String,
    val initiatedByUid: UUID,
    val comment: String?,
) : DomainEventData
