package io.smileinspector.cms.client.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

@Serdeable
@Introspected
data class PerformOperationRequestDto(
    @field:NotBlank @field:Size(max = 50) val operationCode: String,
    @field:NotBlank @field:Size(max = 247) val idempotencyKey: String,
    @field:Size(max = 255) val sourceReference: String? = null,
)
