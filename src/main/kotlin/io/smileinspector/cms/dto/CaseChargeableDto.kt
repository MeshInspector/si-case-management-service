package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.NotNull

@Serdeable
@Introspected
data class CaseChargeableDto(
    @param:NotNull(message = "isChargeable is required") val isChargeable: Boolean,
)
