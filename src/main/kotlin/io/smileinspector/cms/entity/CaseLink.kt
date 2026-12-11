package io.smileinspector.cms.entity

import io.micronaut.core.annotation.Introspected
import io.micronaut.core.annotation.Nullable
import io.micronaut.data.annotation.GeneratedValue
import io.micronaut.data.annotation.Id
import io.micronaut.data.annotation.MappedEntity
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.data.annotation.TypeDef
import io.micronaut.data.model.DataType
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.dto.CaseLinkRelation
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@MappedEntity(value = "case_links")
@Introspected
data class CaseLink(
    @field:Id
    @field:GeneratedValue(GeneratedValue.Type.AUTO)
    val id: Long = 0,

    @MappedProperty(value = "from_case_id")
    val fromCaseId: Long,

    @MappedProperty(value = "to_case_id")
    val toCaseId: Long,

    @MappedProperty(value = "link_type")
    val linkType: CaseLinkType,

    @Nullable
    @MappedProperty(value = "created_by_user_uid")
    val createdByUserUid: UUID? = null,

    @field:TypeDef(type = DataType.TIMESTAMP)
    @MappedProperty(value = "created_at")
    val createdAt: OffsetDateTime = OffsetDateTime.now(),
) {
    companion object {
        fun of(caseId: Long, linkedCaseId: Long, relation: CaseLinkRelation, createdByUserUid: UUID? = null): CaseLink {
            val (fromCaseId, toCaseId) = when (relation) {
                CaseLinkRelation.REFINED_CASE -> caseId to linkedCaseId
                CaseLinkRelation.REFINEMENT -> linkedCaseId to caseId
            }
            return CaseLink(
                fromCaseId = fromCaseId,
                toCaseId = toCaseId,
                linkType = CaseLinkType.REFINEMENT,
                createdByUserUid = createdByUserUid,
            )
        }
    }
}
