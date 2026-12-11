package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.data.model.Page
import io.micronaut.serde.annotation.Serdeable

@Introspected
@Serdeable
class PaginatedCasesListResponse(
    items: List<CaseResponse> = emptyList(),
    totalCount: Long = 0L,
    totalPages: Int = 0,
    pageNumber: Int = 0,
    hasNext: Boolean = false,
    hasPrev: Boolean = false,
) : PaginatedListResponse<CaseResponse>(
    items = items,
    totalCount = totalCount,
    totalPages = totalPages,
    pageNumber = pageNumber,
    hasNext = hasNext,
    hasPrev = hasPrev,
) {
    val data: List<CaseResponse>
        get() = this.items

    companion object {
        fun from(page: Page<*>, items: List<CaseResponse>): PaginatedCasesListResponse {
            return PaginatedCasesListResponse(
                items = items,
                totalCount = page.totalSize,
                totalPages = page.totalPages,
                pageNumber = page.pageNumber,
                hasNext = page.hasNext(),
                hasPrev = page.hasPrevious(),
            )
        }
    }
}
