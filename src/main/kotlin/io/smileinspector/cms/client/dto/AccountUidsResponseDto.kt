package io.smileinspector.cms.client.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.dto.ListResponse
import java.util.UUID

@Serdeable
@Introspected
open class AccountUidsResponseDto(
    items: List<AccountWithOwnerDto> = emptyList(),
) : ListResponse<AccountWithOwnerDto>(items)

@Serdeable
@Introspected
data class AccountWithOwnerDto(
    val uid: String,
    val accountName: String,
    val disabled: Boolean = false,
    val ownerUid: UUID? = null,
    val appName: AppName,
    val ownerFirstName: String = "",
    val ownerLastName: String = "",
    val ownerEmail: String,
    val systemAccount: Boolean,
)
