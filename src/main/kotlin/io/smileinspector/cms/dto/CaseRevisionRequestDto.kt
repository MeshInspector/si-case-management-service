package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
data class CaseRevisionRequestDto(
    // revisionUid was incorrectly generated on clients (SI) so it can be a random string
    // therefore we should accept strings
    val revisionUid: String,
    val revisionName: String,
)
