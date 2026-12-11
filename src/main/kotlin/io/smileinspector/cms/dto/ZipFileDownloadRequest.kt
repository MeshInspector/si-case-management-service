package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
data class ZipFileDownloadRequest(
    val keys: Set<String>,
    val outputKey: String,
    val region: String?
)
