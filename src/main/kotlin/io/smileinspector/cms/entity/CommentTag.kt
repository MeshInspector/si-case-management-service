package io.smileinspector.cms.entity

import io.micronaut.core.annotation.Introspected
import io.micronaut.data.annotation.GeneratedValue
import io.micronaut.data.annotation.Id
import io.micronaut.data.annotation.MappedEntity
import io.micronaut.data.annotation.TypeDef
import io.micronaut.data.model.DataType
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.dto.CommentTagDto
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@MappedEntity("comment_tags")
@Introspected
data class CommentTag(
    @field:Id
    @GeneratedValue(GeneratedValue.Type.AUTO)
    val id: Long = 0,

    val uid: UUID = UUID.randomUUID(),

    val commentId: Long,

    val nameText: String,

    var valueText: String,

    var isHidden: Boolean = false,

    @field:TypeDef(type = DataType.TIMESTAMP)
    val createdAt: OffsetDateTime = OffsetDateTime.now(),

    @field:TypeDef(type = DataType.TIMESTAMP)
    var updatedAt: OffsetDateTime = OffsetDateTime.now(),

    val createdByUid: UUID,

    var updatedByUid: UUID? = null

) {
    companion object {
        fun from(commentId: Long, dto: CommentTagDto, userUid: UUID): CommentTag {
            return CommentTag(
                commentId = commentId,
                nameText = dto.name,
                valueText = dto.value,
                isHidden = dto.isHidden,
                createdByUid = userUid,
                updatedByUid = userUid
            )
        }
    }
}

