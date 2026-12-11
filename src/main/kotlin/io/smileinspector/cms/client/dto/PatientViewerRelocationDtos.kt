package io.smileinspector.cms.client.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
data class RelocatePatientViewerFilesRequestDto(
    val sourceRegion: String?,
    val targetRegion: String,
)

@Serdeable
@Introspected
data class RelocatePatientViewerFilesResponseDto(
    val tokenIds: List<String> = emptyList(),
    val fileCount: Int = 0,
)

@Serdeable
@Introspected
data class DeleteRelocatedPatientViewerFilesRequestDto(
    val region: String?,
    val tokenIds: List<String>,
)

@Serdeable
@Introspected
data class DeleteRelocatedPatientViewerFilesResponseDto(
    val tokenIds: List<String> = emptyList(),
    val fileCount: Int = 0,
)
