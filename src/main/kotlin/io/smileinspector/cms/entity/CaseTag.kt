package io.smileinspector.cms.entity

import io.micronaut.core.annotation.Introspected
import io.micronaut.data.annotation.GeneratedValue
import io.micronaut.data.annotation.Id
import io.micronaut.data.annotation.MappedEntity
import io.micronaut.data.annotation.TypeDef
import io.micronaut.data.model.DataType
import io.micronaut.serde.annotation.Serdeable
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@MappedEntity("case_tags")
@Introspected
data class CaseTag(
    @field:Id
    @GeneratedValue(GeneratedValue.Type.AUTO)
    val id: Long = 0,

    val caseId: Long,

    val nameText: String,

    var valueText: String,

    var isHidden: Boolean = false,

    @field:TypeDef(type = DataType.TIMESTAMP)
    val createdAt: OffsetDateTime = OffsetDateTime.now(),

    @field:TypeDef(type = DataType.TIMESTAMP)
    var updatedAt: OffsetDateTime = OffsetDateTime.now(),

    val createdByUid: UUID
) {
    companion object {
        const val REGION = "region"
        val SYSTEM_TAGS = setOf(REGION)
    }
}
