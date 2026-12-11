package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.NotBlank

@Serdeable
@Introspected
data class CaseCommentDto(
    @NotBlank(message = "Content is required and cannot be blank")
    val content: String,
    val tags: List<CommentTagDto> = emptyList()
)