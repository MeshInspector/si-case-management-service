package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.NotBlank
import java.time.OffsetDateTime

@Serdeable
@Introspected
data class CaseLinkDto(
    val linkType: CaseLinkRelation,

    @field:NotBlank(message = "Linked case code is required and cannot be blank")
    val caseCode: String,

    val createdAt: OffsetDateTime? = null,
)
