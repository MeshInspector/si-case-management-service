package io.smileinspector.cms.client.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.time.OffsetDateTime

@Serdeable
@Introspected
data class MetricItemDto(
    val timestamp: OffsetDateTime,
    val serviceName: String,
    val serviceVersion: String? = null,
    val metricName: String,
    val metricValue: Double,
    val customFields: Map<String, String>? = null,
)
