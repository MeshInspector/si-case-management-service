package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.NotBlank

@Serdeable
@Introspected
data class CommentTagDto(
    @param:NotBlank(message = "Comment tag name is required")
    val name: String,
    val value: String = "",
    val isHidden: Boolean = false
)
