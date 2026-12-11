package io.smileinspector.cms.service

import io.micronaut.data.model.Pageable
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.cms.client.UsersApiClient
import io.smileinspector.cms.client.dto.UserDto
import io.smileinspector.cms.client.dto.UserUidsRequestDto
import io.smileinspector.cms.dto.CaseCommentDto
import io.smileinspector.cms.dto.CaseCommentResponseDto
import io.smileinspector.cms.dto.CommentTagResponseDto
import io.smileinspector.cms.dto.PaginatedCommentsListResponse
import io.smileinspector.cms.entity.CaseComment
import io.smileinspector.cms.repository.CaseCommentRepository
import io.smileinspector.cms.repository.CaseRepository
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.util.*

@Singleton
open class CaseCommentService(
    private val caseCommentRepository: CaseCommentRepository,
    private val caseRepository: CaseRepository,
    private val commentTagService: CommentTagService,
    private val usersApiClient: UsersApiClient,
    private val accessControlService: AccessControlService,
    private val history: CaseHistoryService,
) {
    private val log = LoggerFactory.getLogger(this::class.java)

    @Transactional
    open suspend fun findAllByCaseCode(caseCode: String, pageable: Pageable): Optional<PaginatedCommentsListResponse> {
        val case = caseRepository.findOneByCode(caseCode).orElse(null) ?: return Optional.empty()
        if (!accessControlService.canViewCase(case)) {
            log.warn("User attempted to view comments for a case they do not have permission to access. Case code: $caseCode")
            throw IllegalAccessException("Insufficient permissions to read comments for case $caseCode")
        }
        val commentsPage = caseCommentRepository.findAllByCaseCode(case.code, pageable)
        val commentsList = commentsPage.toList()
        val userUids = commentsList.map { it.createdByUid }.distinct()
        if (userUids.isEmpty()) {
            return Optional.of(
                PaginatedCommentsListResponse.from(
                    items = emptyList(),
                    commentsPage = commentsPage
                )
            )
        }
        val usersResponse = usersApiClient.getUsersByUids(
            UserUidsRequestDto(userUids)
        )
        val usersByUid: Map<UUID, UserDto> = usersResponse.items.associateBy { it.uid }
        val comments = commentsList.map { comment ->
            val user = usersByUid[comment.createdByUid]
            val commentTags = comment.commentTags.map { CommentTagResponseDto.from(it) }
            CaseCommentResponseDto.from(comment, user, commentTags)
        }
        return Optional.of(
            PaginatedCommentsListResponse.from(
                items = comments,
                commentsPage = commentsPage
            )
        )
    }

    @Transactional
    open suspend fun create(caseCode: String, dto: CaseCommentDto): Optional<CaseCommentResponseDto> {
        val case = caseRepository.findOneByCode(caseCode).orElse(null) ?: return Optional.empty()

        if (!accessControlService.canCreateCommentForCase(case)) {
            log.warn("User attempted to create a comment for a case they do not have permission to access. Case code: $caseCode")
            throw IllegalAccessException("Insufficient permissions to create comment for case $caseCode")
        }
        val user = usersApiClient.getCurrentUser()

        val savedComment = caseCommentRepository.save(
            CaseComment(
                case = case,
                createdByUid = user.uid,
                content = dto.content,
                uid = UUID.randomUUID()
            )
        )

        val responseDto = if (dto.tags.isNotEmpty()) {
            commentTagService.addListByCommentUid(caseCode, savedComment.uid, dto.tags)
            val savedTags = commentTagService.listByCommentUid(caseCode, savedComment.uid)

            history.commentAdded(case, savedComment)
            CaseCommentResponseDto.from(savedComment, user, savedTags.items)
        } else {
            history.commentAdded(case, savedComment)
            CaseCommentResponseDto.from(savedComment, user)
        }

        return Optional.of(responseDto)
    }

    @Transactional
    open suspend fun deleteByUid(caseCode: String, commentUid: UUID): Optional<CaseComment> {
        val case = caseRepository.findOneByCode(caseCode).orElse(null) ?: return Optional.empty()
        if (!accessControlService.canEditCase(case)) {
            log.warn("User attempted to delete comment for a case they do not have permission to access. Case code: $caseCode")
            throw IllegalAccessException("Insufficient permissions to delete comments for case $caseCode")
        }

        val maybeComment = caseCommentRepository.findByUid(commentUid).filter { !it.case.deleted }
        if (maybeComment.isPresent) {
            val comment = maybeComment.get()

            if (!accessControlService.canDeleteComment(comment)) {
                log.warn("User attempted to delete a comment they do not have permission to delete. Case code: $caseCode")
                throw IllegalAccessException("Insufficient permissions to delete comment $commentUid")
            }

            log.info("Deleting comment with UID: ${comment.uid}")

            commentTagService.deleteAllByCommentUid(caseCode, comment.uid)
            caseCommentRepository.delete(comment)

            history.commentRemoved(case, comment)
        }
        return maybeComment
    }
}
