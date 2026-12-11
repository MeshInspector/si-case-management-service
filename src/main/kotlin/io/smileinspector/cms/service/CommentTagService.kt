package io.smileinspector.cms.service

import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.cms.dto.CommentTagDto
import io.smileinspector.cms.dto.CommentTagListResponse
import io.smileinspector.cms.dto.CommentTagResponseDto
import io.smileinspector.cms.dto.ListResponse
import io.smileinspector.cms.entity.CommentTag
import io.smileinspector.cms.exceptions.ObjectNotFoundException
import io.smileinspector.cms.repository.CaseCommentRepository
import io.smileinspector.cms.repository.CommentTagRepository
import jakarta.inject.Singleton
import kotlinx.coroutines.flow.toList
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime
import java.util.UUID

@Singleton
open class CommentTagService(
    private val caseCommentRepository: CaseCommentRepository,
    private val commentTagRepository: CommentTagRepository,
    private val userSecurityContext: UserSecurityContext,
    private val accessControlService: AccessControlService,
    private val historyService: CaseHistoryService
) {
    private val log = LoggerFactory.getLogger(this::class.java)

    @Transactional
    open suspend fun addListByCommentUid(caseCode: String, commentUid: UUID, requestTagDtoList: List<CommentTagDto>) {
        val savedComment = caseCommentRepository.findByUid(commentUid).filter { !it.case.deleted }.orElseThrow {
            log.info("Case comment $commentUid for creating or updating tags not found")
            ObjectNotFoundException("Comment for case $caseCode not found")
        }
        validateCaseCode(caseCode, savedComment.case.code)

        val currentUserUid = userSecurityContext.getCurrentUserUid()

        val existingTags = savedComment.commentTags.associateBy { it.nameText }
        val (tagsToCreateDto, tagsToUpdateDto) =
            requestTagDtoList.partition { !existingTags.containsKey(it.name) }

        val updateTags = tagsToUpdateDto.mapNotNull { dto ->
            existingTags[dto.name]?.takeIf {
                it.valueText != dto.value || it.isHidden != dto.isHidden
            }?.apply {
                valueText = dto.value
                isHidden = dto.isHidden
                updatedAt = OffsetDateTime.now()
                updatedByUid = currentUserUid
            }
        }

        val newTags = tagsToCreateDto.map { dto ->
            CommentTag.from(savedComment.id, dto, currentUserUid)
        }

        val savedTags = mutableListOf<CommentTagResponseDto>()
        if (updateTags.isNotEmpty()) {
            savedTags += commentTagRepository.updateAll(updateTags).toList()
                .map { CommentTagResponseDto.from(it) }
        }
        if (newTags.isNotEmpty()) {
            savedTags += commentTagRepository.saveAll(newTags).toList()
                .map { CommentTagResponseDto.from(it) }
        }

        if (savedTags.isNotEmpty()) {
            historyService.commentTagsModified(savedComment.case, savedComment.uid, savedTags)
        }
    }

    @Transactional
    open suspend fun listByCommentUid(caseCode: String, commentUid: UUID): ListResponse<CommentTagResponseDto> {
        val savedComment = caseCommentRepository.findByUid(commentUid).filter { !it.case.deleted }.orElseThrow {
            log.info("Case comment $commentUid for listing tags not found")
            ObjectNotFoundException("Comment for case $caseCode not found")
        }
        validateCaseCode(caseCode, savedComment.case.code)

        val tagsDto = savedComment.commentTags.map { CommentTagResponseDto.from(it) }
        return CommentTagListResponse(tagsDto)
    }

    @Transactional
    open suspend fun deleteAllByCommentUid(caseCode: String, commentUid: UUID) {
        val savedComment = caseCommentRepository.findByUid(commentUid).filter { !it.case.deleted }.orElseThrow {
            log.info("Case comment $commentUid for deleting tags not found")
            ObjectNotFoundException("Comment for case $caseCode not found")
        }
        validateCaseCode(caseCode, savedComment.case.code)

        if (!accessControlService.canDeleteComment(savedComment)) {
            log.warn("User attempted to delete tags for comment $commentUid they do not have permission to access. Case code: $caseCode")
            throw IllegalAccessException("Insufficient permissions to delete tags for comment. Case code: $caseCode")
        }

        val commentTagsSnapshot = savedComment.commentTags
            .map { CommentTagResponseDto.from(it) }

        commentTagRepository.deleteAll(savedComment.commentTags)

        historyService.commentTagsRemoved(savedComment.case, savedComment.uid, commentTagsSnapshot)
    }

    private fun validateCaseCode(requestedCode: String, savedCode: String) {
        if (requestedCode != savedCode) {
            log.warn("Case codes do not match. Requested: $requestedCode, saved: $savedCode")
            throw IllegalArgumentException("Case codes do not match. Requested: $requestedCode, saved: $savedCode")
        }
    }
}
