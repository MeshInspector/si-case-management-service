package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.util.UUID

@Serdeable
@Introspected
data class CaseReportResponse(
    val caseCode: String,
    val patient: CaseReportPerson,
    val doctor: CaseReportPerson,
    val doctorNotes: String?,
    val photos: List<CaseReportFile> = emptyList(),
    val revisions: List<CaseReportRevision> = emptyList(),
)

@Serdeable
@Introspected
data class CaseReportPerson(
    val firstName: String?,
    val lastName: String?,
)

@Serdeable
@Introspected
data class CaseReportFile(
    val uid: UUID,
    val filePath: String,
    val url: String,
    val expiresIn: Int,
)

@Serdeable
@Introspected
data class CaseReportPreview(
    val projection: String,
    val stage: String,
    val uid: UUID,
    val filePath: String,
    val url: String,
    val expiresIn: Int,
)

@Serdeable
@Introspected
data class CaseReportRevision(
    val revisionUid: String,
    val revisionName: String,
    val revisionParentName: String?,
    val revisionParentUid: String?,
    val status: String,
    val isMain: Boolean,
    val createdAt: String?,
    val aligners: CaseReportAligners,
    val teeth: List<CaseReportTooth> = emptyList(),
    val ipr: List<CaseReportIpr> = emptyList(),
    val previews: List<CaseReportPreview> = emptyList(),
)

@Serdeable
@Introspected
data class CaseReportAligners(
    val upper: CaseReportAlignerSteps,
    val lower: CaseReportAlignerSteps,
)

@Serdeable
@Introspected
data class CaseReportAlignerSteps(
    val active: Int,
    val passive: Int,
)

@Serdeable
enum class CaseReportToothStatus { NORMAL, LOCKED, MISSING, EXTRACTED, UNKNOWN }

@Serdeable
enum class CaseReportAttachmentType { ADDITIVE, SUBTRACTIVE, NONE, UNKNOWN }

@Serdeable
@Introspected
data class CaseReportTooth(
    val fdi: Int,
    val status: CaseReportToothStatus,
    val extractedOnStage: Int?,
    val movement: CaseReportStageRange?,
    val attachments: List<CaseReportAttachment> = emptyList(),
)

@Serdeable
@Introspected
data class CaseReportStageRange(
    val startStage: Int,
    val endStage: Int,
)

@Serdeable
@Introspected
data class CaseReportAttachment(
    val type: CaseReportAttachmentType,
    val startStage: Int?,
    val endStage: Int?,
    val libraryName: String?,
    val shapeName: String?,
    val connectionType: String?,
)

@Serdeable
@Introspected
data class CaseReportIpr(
    val fdi: Int,
    val nextFdi: Int,
    val total: Double,
    val stages: List<CaseReportIprStage> = emptyList(),
)

@Serdeable
@Introspected
data class CaseReportIprStage(
    val stage: Int,
    val value: Double,
)
