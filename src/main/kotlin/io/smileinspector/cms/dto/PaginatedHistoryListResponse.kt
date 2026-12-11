package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.data.model.Page
import io.micronaut.serde.annotation.Serdeable

@Introspected
@Serdeable
class PaginatedHistoryListResponse(
    items: List<CaseHistoryItemDto> = emptyList(),
    totalCount: Long = 0L,
    totalPages: Int = 0,
    pageNumber: Int = 0,
    hasNext: Boolean = false,
    hasPrev: Boolean = false,
) : PaginatedListResponse<CaseHistoryItemDto>(
    items = items,
    totalCount = totalCount,
    totalPages = totalPages,
    pageNumber = pageNumber,
    hasNext = hasNext,
    hasPrev = hasPrev,
) {
    companion object {
        fun from(historyItems: List<CaseHistoryItemDto>, page: Page<*>): PaginatedHistoryListResponse {
            return PaginatedHistoryListResponse(
                items = historyItems.toList(),
                totalCount = page.totalSize,
                totalPages = page.totalPages,
                pageNumber = page.pageNumber,
                hasNext = page.hasNext(),
                hasPrev = page.hasPrevious(),
            )
        }
    }
}
