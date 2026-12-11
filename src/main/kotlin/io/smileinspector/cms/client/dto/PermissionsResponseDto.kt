package io.smileinspector.cms.client.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.util.UUID

@Serdeable
@Introspected
data class PermissionsResponseDto(
    val userUid: UUID,
    val userEmail: String,
    val disabled: Boolean,
    val username: String,
    val accountUid: UUID,
    val accountName: String,
    val permissions: List<Permission>,
    val additionalRestrictions: AdditionalRestrictions? = null,
    val regionRestrictedAccess: Boolean = false,
) {
    @Serdeable
    @Introspected
    data class AdditionalRestrictions(
        val caseCode: String? = null,
        val filePaths: List<String>? = null,
    )

    @Serdeable
    @Introspected
    data class Permission(
        val permissionUid: UUID,
        val permissionCode: String
    )
}
