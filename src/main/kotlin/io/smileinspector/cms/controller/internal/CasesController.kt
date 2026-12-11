package io.smileinspector.cms.controller.internal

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
import io.micronaut.http.annotation.Put
import io.micronaut.http.annotation.Status
import io.micronaut.http.exceptions.HttpStatusException
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.cms.annotation.PermissionsAllowed
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.dto.CaseChargeableDto
import io.smileinspector.cms.dto.CaseExportResetResponseDto
import io.smileinspector.cms.dto.CopyCaseRequestDto
import io.smileinspector.cms.dto.LockStateDto
import io.smileinspector.cms.dto.SyncingCasesResponse
import io.smileinspector.cms.dto.CaseResponse
import io.smileinspector.cms.service.AccessControlService
import io.smileinspector.cms.service.CaseCopyService
import io.smileinspector.cms.service.CaseResponseEnricher
import io.smileinspector.cms.service.CaseService
import io.smileinspector.cms.service.CaseSyncService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.slf4j.LoggerFactory

@Controller("/v1/cases")
@Tag(name = "Cases")
@OpenAPIGroup("private")
open class CasesController(
    private val caseCopyService: CaseCopyService,
    private val caseService: CaseService,
    private val caseSyncService: CaseSyncService,
    private val caseResponseEnricher: CaseResponseEnricher,
    private val accessControlService: AccessControlService,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @PermissionsAllowed(Permission.ROOT_ADMIN)
    @Post("/{code}/copy")
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.CREATED)
    open suspend fun copyToAnotherAccount(@PathVariable code: String, @Valid @Body request: CopyCaseRequestDto): CaseResponse {
        accessControlService.checkCaseRestriction(code)
        val copiedCase = caseCopyService.copyToAnotherAccount(code, request.targetAccountUid)
        return caseResponseEnricher.toResponse(copiedCase)
    }

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Get("/syncing")
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun findSyncingCases(): SyncingCasesResponse {
        accessControlService.checkNotCaseRestricted()
        return SyncingCasesResponse(caseSyncService.findSyncingByCurrentUser())
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Post("/{code}/sync")
    @Consumes(MediaType.ALL)
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun startSync(@PathVariable code: String): LockStateDto {
        accessControlService.checkCaseRestriction(code)
        val lockState = caseService.getLockState(code)
            .orElse(LockStateDto(caseCode = code))
        if (!lockState.canBeModified) {
            throw HttpStatusException(HttpStatus.LOCKED, "Case with code $code is locked by another user")
        }

        return caseSyncService.startSync(code).orElseThrow {
            HttpStatusException(HttpStatus.NOT_FOUND, "Case with code $code not found")
        }
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Delete("/{code}/sync")
    @Consumes(MediaType.ALL)
    @Status(HttpStatus.NO_CONTENT)
    open suspend fun stopSync(@PathVariable code: String): HttpStatus {
        accessControlService.checkCaseRestriction(code)
        caseSyncService.stopSync(code).orElseThrow {
            HttpStatusException(HttpStatus.NOT_FOUND, "Case with code $code not found")
        }
        return HttpStatus.NO_CONTENT
    }

    @PermissionsAllowed(Permission.ROOT_ADMIN)
    @Put("/{code}/chargeable")
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.APPLICATION_JSON)
    open suspend fun setChargeable(@PathVariable code: String, @Valid @Body request: CaseChargeableDto): CaseResponse {
        accessControlService.checkCaseRestriction(code)
        val updatedCase = caseService.setChargeable(code, request.isChargeable)
        return caseResponseEnricher.toResponse(updatedCase)
    }

    @PermissionsAllowed(Permission.ROOT_ADMIN)
    @Post("/{code}/exports/reset")
    @Consumes(MediaType.ALL)
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun resetExports(@PathVariable code: String): CaseExportResetResponseDto {
        accessControlService.checkCaseRestriction(code)
        val resetCount = caseService.resetExports(code)
        return CaseExportResetResponseDto(caseCode = code, resetCount = resetCount)
    }

    /**
     * Temporary API to test error logging in production. Not intended to be used in production or called by any client.
     */
    @Produces(MediaType.APPLICATION_JSON)
    @Get("/exception")
    @Status(HttpStatus.OK)
    @PermissionsAllowed(Permission.ROOT_ADMIN)
    open suspend fun logError() {
        logger.error("This is a test error log", RuntimeException("Test exception for logging"))
    }
}
