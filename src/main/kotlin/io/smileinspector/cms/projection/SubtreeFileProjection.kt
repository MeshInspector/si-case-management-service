package io.smileinspector.cms.projection

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
data class SubtreeFileProjection(
    val key: String,
    val status: String,
)
