package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.Size

@Serdeable
@Introspected
data class CaseStatusDto(
    @Size(max = 64, message = "Status must not exceed 64 characters")
    val status: String
)
