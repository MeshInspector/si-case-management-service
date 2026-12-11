package io.smileinspector.cms.dto

import io.micronaut.serde.annotation.Serdeable
import java.time.Instant

@Serdeable
data class SyncStateResponse(
    val syncReferenceTime: String = Instant.now().toString() // ISO 8601
)