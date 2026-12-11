package io.smileinspector.cms.dto

import io.micronaut.serde.annotation.Serdeable
import java.time.Instant

@Serdeable
data class HealthCheckResponseDto(
    val status: String = "UP",
    val message: String = "OK",
    val timestamp: String = Instant.now().toString(),
    val application: String = "case-management-service",
)
