package io.smileinspector.cms.controller.external

import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Produces
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.cms.annotation.PermissionsAllowed
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.dto.CaseApplicationLinksDto
import io.smileinspector.cms.service.AccessControlService
import io.smileinspector.cms.service.CaseApplicationLinksService
import io.swagger.v3.oas.annotations.tags.Tag

@Controller("/v1/cases/{caseCode}/application-links")
@Tag(name = "Case Application Links")
@OpenAPIGroup("public", "private")
open class CaseApplicationLinksController(
    private val caseApplicationLinksService: CaseApplicationLinksService,
    private val accessControlService: AccessControlService,
) {

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Get
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun findApplicationLinks(@PathVariable caseCode: String): CaseApplicationLinksDto {
        accessControlService.checkCaseRestriction(caseCode)
        accessControlService.checkNotFileRestricted()
        return caseApplicationLinksService.findLinks(caseCode)
    }
}
