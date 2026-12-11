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
import io.smileinspector.cms.dto.CaseTagDto
import io.smileinspector.cms.dto.CaseTagResponseDto
import io.smileinspector.cms.dto.ListResponse
import io.smileinspector.cms.service.CaseTagService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.slf4j.LoggerFactory

@Controller("/v1/cases/{caseCode}/tags")
@Tag(name = "Case Tags")
@OpenAPIGroup("public", "private")
open class CaseTagController(private val caseTagService: CaseTagService) {

    private val log = LoggerFactory.getLogger(this::class.java)

    @Post
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.CREATED)
    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    open suspend fun addList(
        @PathVariable caseCode: String,
        @Valid @Body tagDtoList: List<CaseTagDto>
    ): ListResponse<CaseTagResponseDto> {
        log.info("Adding tags to the case $caseCode. Tags: $tagDtoList")
        return caseTagService.addList(caseCode, tagDtoList)
    }

    @Get
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    open suspend fun list(@PathVariable caseCode: String): ListResponse<CaseTagResponseDto> {
        log.info("Getting tags of the case $caseCode")
        return caseTagService.list(caseCode)
    }

    @Delete
    @Status(HttpStatus.NO_CONTENT)
    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    open suspend fun deleteAll(@PathVariable caseCode: String) {
        log.info("Deleting tags of the case $caseCode")
        caseTagService.deleteAll(caseCode)
    }
}
