package io.smileinspector.cms.projection

import io.micronaut.core.annotation.Introspected
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.serde.annotation.Serdeable
import java.time.OffsetDateTime

@Serdeable
@Introspected
data class CaseFileVersionProjection(
    val key: String,
    @MappedProperty(value = "updated_at") val updatedAt: OffsetDateTime,
)
