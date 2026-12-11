package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.entity.CommentTag
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@Introspected
data class CommentTagResponseDto(
    val uid: UUID,
    val name: String,
    val value: String? = "",
    val isHidden: Boolean = true,
    val createdAt: OffsetDateTime,
    val updatedAt: OffsetDateTime
) {
    companion object {
        fun from(tag: CommentTag): CommentTagResponseDto {
            return CommentTagResponseDto(
                uid = tag.uid,
                name = tag.nameText,
                value = tag.valueText,
                isHidden = tag.isHidden,
                createdAt = tag.createdAt,
                updatedAt = tag.updatedAt
            )
        }
    }
}