package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.Size

@Serdeable
@Introspected
data class CaseMeteredActionRequestDto(
    val action: CaseMeteredAction,

    @field:Size(max = 255)
    val idempotencyKey: String? = null,
)
