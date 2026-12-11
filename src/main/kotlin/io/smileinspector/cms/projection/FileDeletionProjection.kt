package io.smileinspector.cms.projection

import io.micronaut.core.annotation.Introspected
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.serde.annotation.Serdeable
import java.time.OffsetDateTime

@Serdeable
@Introspected
data class FileDeletionProjection(
    @MappedProperty(value = "file_name") val fileName: String,
    @MappedProperty(value = "deleted_at") val deletedAt: OffsetDateTime,
)
