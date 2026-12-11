package io.smileinspector.cms.entity

import io.micronaut.core.annotation.Introspected
import io.micronaut.data.annotation.GeneratedValue
import io.micronaut.data.annotation.Id
import io.micronaut.data.annotation.MappedEntity
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.data.annotation.Relation
import io.micronaut.data.annotation.TypeDef
import io.micronaut.data.model.DataType
import io.micronaut.serde.annotation.Serdeable
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@MappedEntity("case_history")
@Introspected
data class CaseHistory(
    @field:Id
    @field:GeneratedValue(GeneratedValue.Type.AUTO)
    val id: Long = 0,

    val uid: UUID = UUID.randomUUID(),

    @field:TypeDef(type = DataType.TIMESTAMP)
    @MappedProperty(value = "created_at")
    val createdAt: OffsetDateTime = OffsetDateTime.now(),

    @Relation(value = Relation.Kind.MANY_TO_ONE)
    val case: Case,

    @MappedProperty(value = "actor_uid")
    val actorUid: UUID? = null,

    @MappedProperty(value = "actor_type")
    val actorType: String = "user",

    @MappedProperty(value = "event_type")
    val eventType: CaseEventType,

    @field:TypeDef(type = DataType.JSON)
    val payload: Map<String, Any?>,

    @MappedProperty(value = "schema_version")
    val schemaVersion: Int = 1,

    val visibility: String = "user",
)
