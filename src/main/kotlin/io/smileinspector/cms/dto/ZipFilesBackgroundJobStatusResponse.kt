package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
data class ZipFilesBackgroundJobStatusResponse(
    val jobUid: String,
    val status: String,
    val zipPresignedUrl: String? = null,
    val error: String? = null
)
