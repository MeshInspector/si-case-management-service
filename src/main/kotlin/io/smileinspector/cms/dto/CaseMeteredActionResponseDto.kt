package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
data class CaseMeteredActionResponseDto(
    val case: CaseResponse,
    val billing: CaseMeteredActionBillingDto,
)
