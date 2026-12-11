package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
data class CaseRevisionDto(
    val revisionUid: String,
    val revisionName: String,
    val revisionParentName: String?,
    val status: String,
    val isMain: Boolean,
)

@Serdeable
@Introspected
data class CaseRevisionListResponse(val items: List<CaseRevisionDto> = emptyList())
