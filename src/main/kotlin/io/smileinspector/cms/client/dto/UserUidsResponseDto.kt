package io.smileinspector.cms.client.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.dto.ListResponse
import java.util.UUID

@Serdeable
@Introspected
open class UserUidsResponseDto(
    items: List<UserDto> = emptyList(),
) : ListResponse<UserDto>(items)

@Serdeable
@Introspected
data class UserDto(
    val firstName: String,
    val lastName: String,
    val email: String,
    var accountUid: UUID,
    var accountName: String,
    val username: String,
    val disabled: Boolean = false,
    val systemUser: Boolean = false,
    val uid: UUID = UUID.randomUUID(), //Just to avoid checks
)