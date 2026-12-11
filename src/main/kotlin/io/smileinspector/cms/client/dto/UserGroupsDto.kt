package io.smileinspector.cms.client.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.util.UUID

@Serdeable
@Introspected
data class UserGroupsDto(
    val userUid: UUID,
    val assignedGroups: List<GroupDto> = emptyList(),
    val availableGroups: List<GroupDto> = emptyList(),
)

@Serdeable
@Introspected
data class GroupDto(
    val name: String,
    val accountUid: UUID,
    val disabled: Boolean = false,
    val uid: UUID? = null,
)
