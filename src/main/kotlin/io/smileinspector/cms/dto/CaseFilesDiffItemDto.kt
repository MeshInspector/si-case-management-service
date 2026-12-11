package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.time.OffsetDateTime

@Serdeable
@Introspected
data class CaseFilesDiffItemDto(
    val key: String,
    val fileSize: Long?,
    val checksum: String?,
    val fileUpdatedAt: OffsetDateTime?
)
