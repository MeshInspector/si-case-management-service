package io.smileinspector.cms.event

import io.micronaut.json.tree.JsonNode
import io.micronaut.serde.annotation.Serdeable
import java.util.UUID

data class DomainEvent(
    val detailType: String,
    val accountUid: UUID,
    val data: DomainEventData,
    val eventId: UUID = UUID.randomUUID(),
    val version: Int = 1,
)

@Serdeable
data class DomainEventDetail(
    val eventId: UUID,
    val accountUid: UUID,
    val version: Int,
    val data: JsonNode,
)
