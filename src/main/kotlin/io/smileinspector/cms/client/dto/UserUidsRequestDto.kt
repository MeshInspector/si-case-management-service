package io.smileinspector.cms.client.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.util.*

@Introspected
@Serdeable
data class UserUidsRequestDto(
    val uids: List<UUID>
)