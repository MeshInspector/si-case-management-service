package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.time.OffsetDateTime

@Serdeable
@Introspected
data class CaseFilesDiffRequestDto(
    val clientFiles: List<CaseFilesDiffItemDto>,
    val lastSyncTime: OffsetDateTime?
)