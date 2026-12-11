package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.time.Instant

@Serdeable
@Introspected
data class CaseFilesDiffResponseDto(
    val upload: List<String>,
    val download: List<String>,
    val deleteLocal: List<String>,
    val deleteRemote: List<String>,
    val pending: List<String>,
    val syncReferenceTime: String = Instant.now().toString()
)
