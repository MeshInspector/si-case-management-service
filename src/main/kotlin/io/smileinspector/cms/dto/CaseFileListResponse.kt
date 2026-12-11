package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.data.model.Page
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.entity.CaseFile

@Serdeable
@Introspected
data class CaseFileListResponse(
    val data: List<CaseFileResponse>,
    val totalCount: Long,
    val totalPages: Int,
    val pageNumber: Int,
    val hasNext: Boolean,
    val hasPrev: Boolean,
) {
    companion object {
        fun from(page: Page<CaseFile>): CaseFileListResponse {
            return CaseFileListResponse(
                data = page.content.map { CaseFileResponse.from(it) },
                totalCount = page.totalSize,
                totalPages = page.totalPages,
                pageNumber = page.pageNumber,
                hasNext = page.hasNext(),
                hasPrev = page.hasPrevious()
            )
        }
    }
}
