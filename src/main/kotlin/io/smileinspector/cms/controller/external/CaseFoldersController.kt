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
import io.micronaut.http.annotation.QueryValue
import io.micronaut.http.annotation.Status
import io.micronaut.http.exceptions.HttpStatusException
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.cms.annotation.PermissionsAllowed
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.dto.FolderContentsResponse
import io.smileinspector.cms.dto.FolderPathRequestDto
import io.smileinspector.cms.dto.ZipFilesBackgroundJobStatusResponse
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.service.AccessControlService
import io.smileinspector.cms.service.CaseFolderService
import io.smileinspector.cms.service.CaseService
import io.swagger.v3.oas.annotations.tags.Tag

@Controller("/v1/cases")
@Tag(name = "Folders")
@OpenAPIGroup("public", "private")
open class CaseFoldersController(
    private val caseService: CaseService,
    private val caseFolderService: CaseFolderService,
    private val accessControlService: AccessControlService,
) {
    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Get("/{caseCode}/folders")
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun list(
        @PathVariable caseCode: String,
        @QueryValue path: String?,
        pageable: Pageable,
    ): FolderContentsResponse {
        val case = tryGetCaseIgnoreLock(caseCode)
        accessControlService.checkNotFileRestricted()
        return caseFolderService.listFolder(case, path, pageable)
    }

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Post("/{caseCode}/folders/download-zip")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun downloadZip(
        @PathVariable caseCode: String,
        @Body dto: FolderPathRequestDto,
    ): ZipFilesBackgroundJobStatusResponse {
        val case = tryGetCaseIgnoreLock(caseCode)
        accessControlService.checkNotFileRestricted()
        return caseFolderService.zipFolder(case, dto.path)
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Delete("/{caseCode}/folders")
    @Consumes(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.NO_CONTENT)
    open suspend fun delete(
        @PathVariable caseCode: String,
        @Body dto: FolderPathRequestDto,
    ) {
        val case = tryGetCase(caseCode)
        accessControlService.checkNotFileRestricted()
        caseFolderService.deleteFolder(case, dto.path)
    }

    private suspend fun tryGetCase(caseCode: String): Case {
        accessControlService.checkCaseRestriction(caseCode)
        val case = caseService.findOneByCode(caseCode).orElseThrow {
            HttpStatusException(HttpStatus.NOT_FOUND, "Case with code $caseCode not found")
        }
        val lockState = accessControlService.getLockState(case)
        if (!lockState.canBeModified) {
            throw HttpStatusException(HttpStatus.LOCKED, "Case with code $caseCode is locked")
        }
        return case
    }

    private suspend fun tryGetCaseIgnoreLock(caseCode: String): Case {
        accessControlService.checkCaseRestriction(caseCode)
        return caseService.findOneByCode(caseCode).orElseThrow {
            HttpStatusException(HttpStatus.NOT_FOUND, "Case with code $caseCode not found")
        }
    }
}
