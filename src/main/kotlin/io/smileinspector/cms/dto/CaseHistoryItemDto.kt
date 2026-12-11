package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.client.dto.UserDto
import io.smileinspector.cms.helper.FormatUtils
import io.smileinspector.cms.helper.FormatUtils.formatUserName
import io.smileinspector.cms.projection.CaseHistoryItem
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@Introspected
class CaseHistoryItemDto(
    val uid: UUID,
    val createdAt: OffsetDateTime,
    val actorUid: UUID?, // Null for system events
    val actorFullName: String,
    val eventType: String,
    val actionDescription: String) {

    companion object {
        fun from(item: CaseHistoryItem, user: UserDto?): CaseHistoryItemDto {
            return CaseHistoryItemDto(
                uid = item.uid,
                createdAt = item.createdAt,
                actorUid = item.actorUid,
                actorFullName = formatUserName(user),
                eventType = item.eventType.name,
                actionDescription = FormatUtils.eventLogFormatterBuilder[item.eventType]?.invoke(item, user) ?: "Unknown action"
            )
        }
    }
}
