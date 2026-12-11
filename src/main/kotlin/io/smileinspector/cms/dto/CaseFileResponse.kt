package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.entity.CaseFile
import io.smileinspector.cms.entity.CaseFileStatus
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@Introspected
data class CaseFileResponse(
    val uid: UUID,
    val key: String,
    val status: CaseFileStatus,
    val caseCode: String,
    val createdAt: OffsetDateTime,
    val updatedAt: OffsetDateTime,
) {
    companion object {
        fun from(caseFile: CaseFile): CaseFileResponse {
            return CaseFileResponse(
                uid = caseFile.uid,
                key = caseFile.key,
                status = caseFile.status,
                caseCode = caseFile.case.code,
                createdAt = caseFile.createdAt,
                updatedAt = caseFile.updatedAt,
            )
        }
    }
}
