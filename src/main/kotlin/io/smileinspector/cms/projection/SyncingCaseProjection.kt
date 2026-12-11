package io.smileinspector.cms.projection

import io.micronaut.core.annotation.Introspected
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.data.annotation.TypeDef
import io.micronaut.data.model.DataType
import io.micronaut.serde.annotation.Serdeable
import java.time.OffsetDateTime

@Serdeable
@Introspected
data class SyncingCaseProjection(
    val code: String,
    @field:TypeDef(type = DataType.TIMESTAMP)
    @MappedProperty(value = "sync_started_at")
    val syncStartedAt: OffsetDateTime?,
)
