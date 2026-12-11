package io.smileinspector.cms.controller.external

import io.micronaut.data.model.Pageable
import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Consumes
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.Produces
import io.micronaut.http.annotation.QueryValue
import io.micronaut.http.annotation.Status
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.cms.annotation.PermissionsAllowed
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.dto.PaginatedHistoryListResponse
import io.smileinspector.cms.dto.WorkflowJobEventRequestDto
import io.smileinspector.cms.entity.CaseEventType
import io.smileinspector.cms.service.AccessControlService
import io.smileinspector.cms.service.CaseHistoryService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.annotation.Nullable
import jakarta.validation.Valid
import java.util.UUID

@Controller("/v1/cases")
@Tag(name = "Case History")
@OpenAPIGroup("public", "private")
open class CaseHistoryController(
    private val caseHistoryService: CaseHistoryService,
    private val accessControlService: AccessControlService,
) {

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Get("/{caseCode}/history")
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun list(
        @PathVariable caseCode: String,
        pageable: Pageable,
        @Nullable @QueryValue actorUid: UUID?,
        @Nullable @QueryValue eventType: CaseEventType?,
        @Nullable @QueryValue searchTerm: String?
        ): PaginatedHistoryListResponse {
        accessControlService.checkCaseRestriction(caseCode)
        return caseHistoryService.findAllByCaseCode(
            caseCode = caseCode,
            actorUid = actorUid,
            eventType = eventType,
            pageable = pageable,
            searchTerm
        )
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Post("/{caseCode}/workflow-job-events")
    @Consumes(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.NO_CONTENT)
    open suspend fun logWorkflowJobEvent(
        @PathVariable caseCode: String,
        @Valid @Body request: WorkflowJobEventRequestDto,
    ) {
        accessControlService.checkCaseRestriction(caseCode)
        caseHistoryService.logWorkflowJobEvent(caseCode, request)
    }
}
