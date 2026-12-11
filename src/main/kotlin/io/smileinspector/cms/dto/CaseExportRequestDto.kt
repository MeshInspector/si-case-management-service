package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty

@Serdeable
@Introspected
data class CaseExportRequestDto(
    @field:NotBlank(message = "caseCode is required")
    val caseCode: String,
    @field:NotEmpty(message = "caseTypes is required")
    val caseTypes: List<@NotBlank(message = "caseType must not be blank") String>,
)
