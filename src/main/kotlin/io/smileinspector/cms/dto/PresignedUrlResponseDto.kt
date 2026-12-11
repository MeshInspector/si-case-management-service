package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.entity.CaseFileStatus
import java.util.UUID

@Serdeable
@Introspected
data class PresignedUrlResponseDto(
    val uid: UUID,
    val filePath: String,
    var status: CaseFileStatus,
    val url: String,
    val expiresIn: Int,
)
