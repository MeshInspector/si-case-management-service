package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.client.dto.UserDto
import io.smileinspector.cms.entity.CaseComment
import io.smileinspector.cms.helper.FormatUtils.formatUserName
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@Introspected
data class CaseCommentResponseDto(
    val uid: UUID,
    val createdAt: OffsetDateTime,
    val createdByUid: UUID,
    val createdByName: String,
    val content: String,
    val tags: List<CommentTagResponseDto>
) {
    companion object {
        fun from(comment: CaseComment, user: UserDto?, commentTags: List<CommentTagResponseDto>? = emptyList()): CaseCommentResponseDto {
            return CaseCommentResponseDto(
                uid = comment.uid,
                createdAt = comment.createdAt,
                createdByUid = comment.createdByUid,
                content = comment.content,
                createdByName = formatUserName(user),
                tags = commentTags?: emptyList()
            )
        }
    }
}