package io.smileinspector.cms.controller.external

import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Consumes
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.Produces
import io.micronaut.http.annotation.Status
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.micronaut.security.rules.SecurityRule
import io.smileinspector.cms.annotation.PermissionsAllowed
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.dto.CaseExportBillingDto
import io.smileinspector.cms.dto.CaseExportChargeDto
import io.smileinspector.cms.dto.CaseExportRequestDto
import io.smileinspector.cms.dto.CaseExportResponseDto
import io.smileinspector.cms.dto.CaseMeteredActionBillingDto
import io.smileinspector.cms.dto.CaseMeteredActionChargeDto
import io.smileinspector.cms.dto.CaseMeteredActionRequestDto
import io.smileinspector.cms.dto.CaseMeteredActionResponseDto
import io.smileinspector.cms.service.AccessControlService
import io.smileinspector.cms.service.CaseMeteredActionService
import io.smileinspector.cms.service.CaseResponseEnricher
import io.smileinspector.cms.service.CaseService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid

@Controller("/v1/cases")
@Tag(name = "Case Actions")
@OpenAPIGroup("public", "private")
open class CaseActionsController(
    private val caseService: CaseService,
    private val caseMeteredActionService: CaseMeteredActionService,
    private val caseResponseEnricher: CaseResponseEnricher,
    private val accessControlService: AccessControlService,
) {
    @PermissionsAllowed(SecurityRule.IS_AUTHENTICATED)
    @Post("/{code}/metered-actions")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun performMeteredAction(
        @PathVariable code: String,
        @Valid @Body request: CaseMeteredActionRequestDto,
    ): CaseMeteredActionResponseDto {
        accessControlService.checkCaseRestriction(code)
        val (case, charge) = caseMeteredActionService.perform(code, request.action, request.idempotencyKey)
        return CaseMeteredActionResponseDto(
            case = caseResponseEnricher.toResponse(case),
            billing = CaseMeteredActionBillingDto(
                charges = listOfNotNull(charge?.let { CaseMeteredActionChargeDto.from(request.action, it) }),
            ),
        )
    }

    @PermissionsAllowed(Permission.WORKFLOW_EXPORT, Permission.ROOT_ADMIN)
    @Post("/export")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun export(@Valid @Body request: CaseExportRequestDto): CaseExportResponseDto {
        accessControlService.checkCaseRestriction(request.caseCode)
        val (case, billings) = caseService.exportCase(request.caseCode, request.caseTypes)
        return CaseExportResponseDto(
            case = caseResponseEnricher.toResponse(case),
            billing = CaseExportBillingDto(
                charges = billings.map { (caseType, response) -> CaseExportChargeDto.from(caseType, response) },
            ),
        )
    }
}
