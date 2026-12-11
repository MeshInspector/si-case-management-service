package io.smileinspector.cms.controller.external

import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Produces
import io.micronaut.http.annotation.QueryValue
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.cms.annotation.PermissionsAllowed
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.dto.CaseReportResponse
import io.smileinspector.cms.service.AccessControlService
import io.smileinspector.cms.service.CaseReportService
import io.swagger.v3.oas.annotations.tags.Tag

@Controller("/v1/cases/{caseCode}/reports")
@Tag(name = "Case Reports")
@OpenAPIGroup("public", "private")
open class CaseReportController(
    private val caseReportService: CaseReportService,
    private val accessControlService: AccessControlService,
) {

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Get("/json")
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun findReport(
        @PathVariable caseCode: String,
        @QueryValue revisionUid: String? = null,
    ): CaseReportResponse {
        accessControlService.checkCaseRestriction(caseCode)
        accessControlService.checkNotFileRestricted()
        return caseReportService.findReport(caseCode, revisionUid)
    }
}
