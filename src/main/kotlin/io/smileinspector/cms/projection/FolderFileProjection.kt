package io.smileinspector.cms.projection

import io.micronaut.core.annotation.Introspected
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.serde.annotation.Serdeable
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@Introspected
data class FolderFileProjection(
    val uid: UUID,
    val key: String,
    val status: String,
    @MappedProperty(value = "file_size") val fileSize: Long?,
    @MappedProperty(value = "created_at") val createdAt: OffsetDateTime,
    @MappedProperty(value = "updated_at") val updatedAt: OffsetDateTime,
)
