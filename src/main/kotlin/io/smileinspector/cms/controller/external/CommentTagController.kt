package io.smileinspector.cms.controller.external

import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Consumes
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Delete
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.Produces
import io.micronaut.http.annotation.Status
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.cms.annotation.PermissionsAllowed
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.dto.CommentTagDto
import io.smileinspector.cms.dto.CommentTagResponseDto
import io.smileinspector.cms.dto.ListResponse
import io.smileinspector.cms.service.AccessControlService
import io.smileinspector.cms.service.CommentTagService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.slf4j.LoggerFactory
import java.util.UUID

@Controller("/v1/cases/{caseCode}/comments/{commentUid}/tags")
@Tag(name = "Comment Tags")
@OpenAPIGroup("public", "private")
open class CommentTagController(
    private val caseCommentTagsService: CommentTagService,
    private val accessControlService: AccessControlService,
) {

    private val log = LoggerFactory.getLogger(this::class.java)

    @Post
    @Consumes(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.CREATED)
    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    open suspend fun addListByCommentUid(
        @PathVariable caseCode: String,
        @PathVariable commentUid: UUID,
        @Valid @Body tagDtoList: List<CommentTagDto>
    ) {
        accessControlService.checkCaseRestriction(caseCode)
        log.info("Adding tags to the comment $commentUid. Tags: $tagDtoList. Case code: $caseCode")
        caseCommentTagsService.addListByCommentUid(caseCode, commentUid, tagDtoList)
    }

    @Get
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    open suspend fun listByCommentUid(
        @PathVariable caseCode: String,
        @PathVariable commentUid: UUID
    ): ListResponse<CommentTagResponseDto> {
        accessControlService.checkCaseRestriction(caseCode)
        log.info("Getting tags by the comment $commentUid. Case code: $caseCode")
        return caseCommentTagsService.listByCommentUid(caseCode, commentUid)
    }

    @Delete
    @Status(HttpStatus.NO_CONTENT)
    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    open suspend fun deleteAllByCommentUid(@PathVariable caseCode: String, @PathVariable commentUid: UUID) {
        accessControlService.checkCaseRestriction(caseCode)
        log.info("Deleting tags by the comment $commentUid. Case code: $caseCode")
        caseCommentTagsService.deleteAllByCommentUid(caseCode, commentUid)
    }
}
