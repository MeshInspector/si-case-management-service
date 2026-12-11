package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.Size

const val MAX_REVISION_REJECT_COMMENT_LENGTH = 2000

@Serdeable
@Introspected
data class CaseRevisionRejectRequestDto(
    val revisionUid: String,
    val revisionName: String,
    @field:Size(
        max = MAX_REVISION_REJECT_COMMENT_LENGTH,
        message = "Comment must not exceed $MAX_REVISION_REJECT_COMMENT_LENGTH characters"
    )
    val comment: String? = null,
)
