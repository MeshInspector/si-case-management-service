package io.smileinspector.cms.controller.external

import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Produces
import io.micronaut.http.annotation.Put
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.cms.annotation.PermissionsAllowed
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.dto.CaseApprovalStatusDto
import io.smileinspector.cms.dto.CaseStatusDto
import io.smileinspector.cms.dto.CaseResponse
import io.smileinspector.cms.service.AccessControlService
import io.smileinspector.cms.service.CaseResponseEnricher
import io.smileinspector.cms.service.CaseStatusService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid

@Controller("/v1/cases")
@Tag(name = "Case Status")
@OpenAPIGroup("public", "private")
open class CaseStatusController(
    private val caseStatusService: CaseStatusService,
    private val caseResponseEnricher: CaseResponseEnricher,
    private val accessControlService: AccessControlService,
) {

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Put("/{code}/status")
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun updateStatus(@PathVariable code: String, @Valid @Body statusDto: CaseStatusDto): CaseResponse {
        accessControlService.checkCaseRestriction(code)
        return caseResponseEnricher.toResponse(caseStatusService.updateStatus(code, statusDto))
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Put("/{code}/approval-status")
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun updateApprovalStatus(@PathVariable code: String, @Valid @Body statusDto: CaseApprovalStatusDto): CaseResponse {
        accessControlService.checkCaseRestriction(code)
        return caseResponseEnricher.toResponse(caseStatusService.updateApprovalStatus(code, statusDto))
    }
}
