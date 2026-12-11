package io.smileinspector.cms.projection

import io.micronaut.core.annotation.Introspected
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.entity.CaseLinkType
import java.time.OffsetDateTime

@Serdeable
@Introspected
data class CaseLinkProjection(
    @MappedProperty(value = "from_case_id") val fromCaseId: Long,
    @MappedProperty(value = "from_case_code") val fromCaseCode: String,
    @MappedProperty(value = "to_case_id") val toCaseId: Long,
    @MappedProperty(value = "to_case_code") val toCaseCode: String,
    @MappedProperty(value = "link_type") val linkType: CaseLinkType,
    @MappedProperty(value = "created_at") val createdAt: OffsetDateTime,
)
