package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
open class ListResponse<T>(
    open val items: List<T> = emptyList()
)

/* Needed for tests mostly to properly parse the response */
@Serdeable
@Introspected
open class CommentTagListResponse(
    items: List<CommentTagResponseDto> = emptyList(),
) : ListResponse<CommentTagResponseDto>(items)