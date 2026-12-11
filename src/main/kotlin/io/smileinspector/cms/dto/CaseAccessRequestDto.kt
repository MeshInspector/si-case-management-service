package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.util.UUID

@Serdeable
@Introspected
data class CaseAccessRequestDto(
    val userUid: UUID? = null,
    val groupUids: List<UUID> = emptyList(),
) {
    fun isEmpty(): Boolean = userUid == null && groupUids.isEmpty()
}
