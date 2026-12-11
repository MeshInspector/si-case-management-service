package io.smileinspector.cms.client.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
data class AccountLimitsDto(
    val maxCasesPerAccountPerDay: Int? = null,
)
