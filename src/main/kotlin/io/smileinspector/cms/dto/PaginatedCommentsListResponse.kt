package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.data.model.Page
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.entity.CaseComment

@Introspected
@Serdeable
class PaginatedCommentsListResponse(
    items: List<CaseCommentResponseDto> = emptyList(),
    totalCount: Long = 0L,
    totalPages: Int = 0,
    pageNumber: Int = 0,
    hasNext: Boolean = false,
    hasPrev: Boolean = false,
) : PaginatedListResponse<CaseCommentResponseDto>(
    items = items,
    totalCount = totalCount,
    totalPages = totalPages,
    pageNumber = pageNumber,
    hasNext = hasNext,
    hasPrev = hasPrev,
) {
    companion object {
        fun from(items: List<CaseCommentResponseDto>, commentsPage: Page<CaseComment>): PaginatedCommentsListResponse {
            return PaginatedCommentsListResponse(
                items = items,
                totalCount = commentsPage.totalSize,
                totalPages = commentsPage.totalPages,
                pageNumber = commentsPage.pageNumber,
                hasNext = commentsPage.hasNext(),
                hasPrev = commentsPage.hasPrevious(),
            )
        }
    }
}