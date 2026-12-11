package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.NotNull
import java.util.UUID

@Serdeable
@Introspected
data class CopyCaseRequestDto(
    @param:NotNull(message = "Target account UID is required") val targetAccountUid: UUID,
)