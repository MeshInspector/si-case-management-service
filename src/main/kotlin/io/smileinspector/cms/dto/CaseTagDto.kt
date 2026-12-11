package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.entity.CaseTag
import jakarta.validation.constraints.NotBlank
import java.time.OffsetDateTime

@Serdeable
@Introspected
data class CaseTagDto(
    @param:NotBlank(message = "Case tag name is required")
    val name: String,
    val value: String = "",
    val isHidden: Boolean = false
)

@Serdeable
@Introspected
data class CaseTagResponseDto(
    val name: String,
    val value: String,
    val isHidden: Boolean,
    val createdAt: OffsetDateTime,
    val updatedAt: OffsetDateTime
) {
    companion object {
        fun from(tag: CaseTag): CaseTagResponseDto {
            return CaseTagResponseDto(
                name = tag.nameText,
                value = tag.valueText,
                isHidden = tag.isHidden,
                createdAt = tag.createdAt,
                updatedAt = tag.updatedAt
            )
        }
    }
}

@Serdeable
@Introspected
open class CaseTagListResponse(
    items: List<CaseTagResponseDto> = emptyList(),
) : ListResponse<CaseTagResponseDto>(items)
