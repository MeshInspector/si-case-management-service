package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.client.dto.PerformOperationResponseDto
import java.math.BigDecimal

@Serdeable
@Introspected
data class CaseExportChargeDto(
    val caseType: String,
    val chargedCredits: BigDecimal,
    val balanceAfter: BigDecimal,
) {
    companion object {
        fun from(caseType: String, response: PerformOperationResponseDto): CaseExportChargeDto =
            CaseExportChargeDto(
                caseType = caseType,
                chargedCredits = response.chargedCredits,
                balanceAfter = response.balanceAfter,
            )
    }
}
