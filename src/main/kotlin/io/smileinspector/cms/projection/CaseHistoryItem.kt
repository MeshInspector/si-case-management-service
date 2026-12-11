package io.smileinspector.cms.projection

import io.micronaut.core.annotation.Introspected
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.entity.CaseEventType
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@Introspected
data class CaseHistoryItem(
    val id: Long,
    val uid: UUID,
    @MappedProperty(value = "created_at")
    val createdAt: OffsetDateTime,
    @MappedProperty(value = "actor_uid")
    val actorUid: UUID?,
    @MappedProperty(value = "actor_type")
    val actorType: String,
    @MappedProperty(value = "event_type")
    val eventType: CaseEventType,
    val payload: Map<String, Any?>,
    @MappedProperty(value = "schema_version")
    val schemaVersion: Int,
    val visibility: String,
)
