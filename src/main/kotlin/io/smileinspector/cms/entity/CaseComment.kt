package io.smileinspector.cms.entity

import io.micronaut.core.annotation.Introspected
import io.micronaut.core.annotation.Nullable
import io.micronaut.data.annotation.GeneratedValue
import io.micronaut.data.annotation.Id
import io.micronaut.data.annotation.MappedEntity
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.data.annotation.Relation
import io.micronaut.data.annotation.TypeDef
import io.micronaut.data.model.DataType
import io.micronaut.serde.annotation.Serdeable

import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@MappedEntity(value = "case_comments")
@Introspected
data class CaseComment(
    @field:Id
    @field:GeneratedValue(GeneratedValue.Type.AUTO)
    val id: Long = 0,

    @Relation(value = Relation.Kind.MANY_TO_ONE)
    @Nullable
    val case: Case,

    val uid: UUID,

    @field:TypeDef(type = DataType.TIMESTAMP)
    @MappedProperty(value = "created_at")
    val createdAt: OffsetDateTime = OffsetDateTime.now(),

    val createdByUid: UUID,

    val content: String,

    @Relation(value = Relation.Kind.ONE_TO_MANY, mappedBy = "commentId")
    val commentTags: List<CommentTag> = emptyList()
)