package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Introspected
@Serdeable
open class PaginatedListResponse<T>(
    override val items: List<T>,
    val totalCount: Long,
    val totalPages: Int,
    val pageNumber: Int,
    val hasNext: Boolean,
    val hasPrev: Boolean,
) : ListResponse<T>(items)
