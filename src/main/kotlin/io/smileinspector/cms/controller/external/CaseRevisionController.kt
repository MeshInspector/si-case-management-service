package io.smileinspector.cms.controller.external

import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Consumes
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.Produces
import io.micronaut.http.annotation.Status
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.cms.annotation.PermissionsAllowed
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.dto.CasePatientShareRequestDto
import io.smileinspector.cms.dto.CaseRevisionListResponse
import io.smileinspector.cms.dto.CaseRevisionRejectRequestDto
import io.smileinspector.cms.dto.CaseRevisionRequestDto
import io.smileinspector.cms.dto.PatientSharedLinkListResponse
import io.smileinspector.cms.service.AccessControlService
import io.smileinspector.cms.service.CaseRevisionService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid

@Controller("/v1/cases/{caseCode}/revisions")
@Tag(name = "Case Revisions")
@OpenAPIGroup("public", "private")
open class CaseRevisionController(
    private val caseRevisionService: CaseRevisionService,
    private val accessControlService: AccessControlService,
) {

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Get
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun findRevisions(
        @PathVariable caseCode: String
    ): CaseRevisionListResponse {
        accessControlService.checkCaseRestriction(caseCode)
        return caseRevisionService.findRevisions(caseCode)
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Post("/reject")
    @Consumes(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.NO_CONTENT)
    open suspend fun rejectRevision(
        @PathVariable caseCode: String,
        @Valid @Body request: CaseRevisionRejectRequestDto
    ) {
        accessControlService.checkCaseRestriction(caseCode)
        caseRevisionService.rejectRevision(caseCode, request)
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Post("/approve")
    @Consumes(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.NO_CONTENT)
    open suspend fun approveRevision(
        @PathVariable caseCode: String,
        @Valid @Body request: CaseRevisionRequestDto
    ) {
        accessControlService.checkCaseRestriction(caseCode)
        caseRevisionService.approveRevision(caseCode, request)
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Post("/patient-share")
    @Consumes(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.NO_CONTENT)
    open suspend fun sharePatientLink(
        @PathVariable caseCode: String,
        @Valid @Body request: CasePatientShareRequestDto
    ) {
        accessControlService.checkCaseRestriction(caseCode)
        caseRevisionService.sharePatientLink(caseCode, request)
    }

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Get("/patient-shares")
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun findPatientSharedLinks(
        @PathVariable caseCode: String
    ): PatientSharedLinkListResponse {
        accessControlService.checkCaseRestriction(caseCode)
        return caseRevisionService.findPatientSharedLinks(caseCode)
    }
}
