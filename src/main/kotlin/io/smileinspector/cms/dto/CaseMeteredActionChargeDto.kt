package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.client.dto.PerformOperationResponseDto
import java.math.BigDecimal

@Serdeable
@Introspected
data class CaseMeteredActionChargeDto(
    val action: CaseMeteredAction,
    val chargedCredits: BigDecimal,
    val balanceAfter: BigDecimal,
) {
    companion object {
        fun from(action: CaseMeteredAction, response: PerformOperationResponseDto): CaseMeteredActionChargeDto =
            CaseMeteredActionChargeDto(
                action = action,
                chargedCredits = response.chargedCredits,
                balanceAfter = response.balanceAfter,
            )
    }
}
