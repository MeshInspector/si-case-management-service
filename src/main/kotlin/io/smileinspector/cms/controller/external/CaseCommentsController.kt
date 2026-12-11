package io.smileinspector.cms.controller.external

import io.micronaut.data.model.Pageable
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
import io.micronaut.http.exceptions.HttpStatusException
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.cms.annotation.PermissionsAllowed
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.dto.CaseCommentDto
import io.smileinspector.cms.dto.CaseCommentResponseDto
import io.smileinspector.cms.dto.PaginatedCommentsListResponse
import io.smileinspector.cms.service.AccessControlService
import io.smileinspector.cms.service.CaseCommentService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.slf4j.LoggerFactory
import java.util.UUID

@Controller("/v1/cases/{caseCode}/comments")
@Tag(name = "Comments")
@OpenAPIGroup("public", "private")
open class CaseCommentsController(
    private val caseCommentService: CaseCommentService,
    private val accessControlService: AccessControlService,
) {
    private val log = LoggerFactory.getLogger(this::class.java)

    @Get
    @Produces(MediaType.APPLICATION_JSON)
    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    open suspend fun list(@PathVariable caseCode: String, pageable: Pageable): PaginatedCommentsListResponse {
        accessControlService.checkCaseRestriction(caseCode)
        return caseCommentService.findAllByCaseCode(caseCode, pageable).orElseThrow {
            HttpStatusException(HttpStatus.NOT_FOUND, "Case with code $caseCode not found")
        }
    }

    @Post
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.CREATED)
    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    open suspend fun create(@PathVariable caseCode: String, @Valid @Body commentDto: CaseCommentDto): CaseCommentResponseDto {
        accessControlService.checkCaseRestriction(caseCode)
        return caseCommentService.create(caseCode, commentDto).orElseThrow {
            HttpStatusException(HttpStatus.NOT_FOUND, "Case with code $caseCode not found")
        }
    }

    @Delete("/{commentUid}")
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.ALL)
    @Status(HttpStatus.NO_CONTENT)
    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    open suspend fun delete(@PathVariable caseCode: String, @PathVariable commentUid: UUID): HttpStatus {
        accessControlService.checkCaseRestriction(caseCode)
        caseCommentService.deleteByUid(caseCode, commentUid).orElseThrow {
            HttpStatusException(HttpStatus.NOT_FOUND, "Comment with uid $commentUid not found")
        }
        return HttpStatus.NO_CONTENT
    }
}
