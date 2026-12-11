package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.entity.Case
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@Introspected
data class CaseResponse(
    val code: String,
    val doctorFirstName: String? = null,
    val doctorLastName: String? = null,
    val patientFirstName: String,
    val patientLastName: String,
    val externalId: String? = null,
    val description: String? = null,
    val caseName: String? = null,
    val status: String? = null,
    val approvalStatus: String? = null,
    val caseType: String? = null,
    val isLocked: Boolean,
    val lockedByUid: UUID? = null,
    val lockedAt: OffsetDateTime?,
    val isSyncing: Boolean,
    val syncStartedByUid: UUID? = null,
    val syncStartedAt: OffsetDateTime? = null,
    val accountUid: UUID? = null,
    val accountName: String? = null,
    val createdByUid: UUID? = null,
    val isChargeable: Boolean = true,
    val linkedCases: List<CaseLinkDto> = emptyList(),
    val tags: List<CaseTagResponseDto> = emptyList(),
    val createdAt: OffsetDateTime,
    val updatedAt: OffsetDateTime,
) {
    companion object {
        fun from(
            case: Case,
            accountName: String? = null,
            linkedCases: List<CaseLinkDto> = emptyList(),
            tags: List<CaseTagResponseDto> = emptyList(),
        ): CaseResponse {
            return CaseResponse(
                code = case.code,
                doctorFirstName = case.doctorFirstName,
                doctorLastName = case.doctorLastName,
                patientFirstName = case.patientFirstName,
                patientLastName = case.patientLastName,
                externalId = case.externalId,
                description = case.description,
                caseName = case.caseName,
                status = case.status,
                approvalStatus = case.approvalStatus,
                caseType = case.caseType,
                isLocked = case.isLocked,
                lockedByUid = case.lockedByUid,
                lockedAt = case.lockedAt,
                isSyncing = case.isSyncing,
                syncStartedByUid = case.syncStartedByUid,
                syncStartedAt = case.syncStartedAt,
                accountUid = case.accountUid,
                accountName = accountName,
                createdByUid = case.createdByUid,
                isChargeable = case.isChargeable,
                linkedCases = linkedCases,
                tags = tags,
                createdAt = case.createdAt,
                updatedAt = case.updatedAt,
            )
        }
    }
}
