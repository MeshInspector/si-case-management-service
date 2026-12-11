package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.NotBlank
import java.util.UUID

@Serdeable
@Introspected
data class MoveCaseFilesRequestDto(
    @field:NotBlank val region: String,
)

@Serdeable
@Introspected
data class CopyCaseFilesRequestDto(
    @field:NotBlank val region: String,
    val accountUid: UUID,
)
