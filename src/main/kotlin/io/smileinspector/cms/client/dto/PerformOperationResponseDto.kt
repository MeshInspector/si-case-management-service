package io.smileinspector.cms.client.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.math.BigDecimal

@Serdeable
@Introspected
data class PerformOperationResponseDto(
    val chargedCredits: BigDecimal,
    val balanceAfter: BigDecimal,
)
