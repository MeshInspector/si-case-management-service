package io.smileinspector.cms.controller.internal

import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.*
import io.micronaut.http.exceptions.HttpStatusException
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.cms.annotation.PermissionsAllowed
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.dto.CopyCaseFilesRequestDto
import io.smileinspector.cms.dto.FilePathsRequestDto
import io.smileinspector.cms.dto.LockStateDto
import io.smileinspector.cms.dto.PresignedUrlResponseDto
import io.smileinspector.cms.dto.UploadsCompleteDto
import io.smileinspector.cms.dto.CaseFilesDiffRequestDto
import io.smileinspector.cms.dto.CaseFilesDiffResponseDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.service.CaseFileService
import io.smileinspector.cms.service.CaseFilesRelocationService
import io.smileinspector.cms.service.CaseService
import io.smileinspector.cms.exceptions.FilesRequiresAdditionalInfoException
import io.smileinspector.cms.service.AccessControlService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.slf4j.LoggerFactory
import java.util.UUID

@Controller("/v1/cases")
@Tag(name = "Files")
@OpenAPIGroup("private")
open class CaseFilesController(
    private val caseService: CaseService,
    private val caseFileService: CaseFileService,
    private val accessControlService: AccessControlService,
    private val caseFilesRelocationService: CaseFilesRelocationService,
) {
    private val log = LoggerFactory.getLogger(this::class.java)

    @PermissionsAllowed(Permission.ROOT_ADMIN)
    @Post("/{caseCode}/files/copy-to-region")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.ACCEPTED)
    open suspend fun copyFiles(
        @PathVariable caseCode: String,
        @Body @Valid dto: CopyCaseFilesRequestDto,
    ): LockStateDto {
        accessControlService.checkNotFileRestricted()
        return caseFilesRelocationService.copy(tryGetCaseIgnoreLock(caseCode), dto.accountUid, dto.region)
    }
    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Post("/{caseCode}/diff")
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun diffCases(
        @PathVariable caseCode: String,
        @Body @Valid caseFilesDiffRequestDto: CaseFilesDiffRequestDto,
    ): CaseFilesDiffResponseDto {
        val case = tryGetCase(caseCode)
        accessControlService.checkNotFileRestricted()
        try {
            return caseFileService.computeCasesDiff(case, caseFilesDiffRequestDto)
        } catch (ex: FilesRequiresAdditionalInfoException) {
            val files = caseFileService.listFilesByFilePaths(case, ex.keys)
            log.error("Some of the files in case $caseCode are missing attributes. Started repopulation of them...", ex)
            // Asynchronously run repopulation of fileSize/checksum/fileLastModified attributes
            // TODO: Consider extracting this method to a separate AWS Lambda function to unload server
            caseFileService.extractAttributesForFilesAsync(files)
            throw HttpStatusException(HttpStatus.TOO_EARLY, "Case with code $caseCode is being processed. Please try again in a few seconds")
        } catch (ex: Exception) {
            log.error("Error occurred while computing diff for case $caseCode", ex)
            throw HttpStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Error occurred while computing diff for case $caseCode")
        }
    }

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Get("/{caseCode}/files/{fileUid}/download-url/lock-free")
    @Deprecated("Use /files/{fileUid}/download-url endpoint instead, which supports ignoreLock parameter to allow creating download urls even when case is locked. This endpoint will be removed in future versions.")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun createDownloadUrlLockFree(
        @PathVariable caseCode: String,
        @PathVariable fileUid: UUID
    ): PresignedUrlResponseDto {
        val case = tryGetCaseIgnoreLock(caseCode)
        val file = caseFileService.findOneByUid(case, fileUid).orElseThrow {
            HttpStatusException(HttpStatus.NOT_FOUND, "File with uid  $fileUid for case code $caseCode not found")
        }
        accessControlService.checkFilePathsRestriction(listOf(file.key))
        return caseFileService.makeDownloadUrl(case, file).let {
            PresignedUrlResponseDto(
                uid = it.caseFile.uid,
                filePath = it.caseFile.key,
                status = it.caseFile.status,
                url = it.url,
                expiresIn = it.expiresIn
            )
        }
    }

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Post("/{caseCode}/files/download-url/lock-free")
    @Deprecated("Use /files/download-url endpoint instead, which supports ignoreLock parameter to allow creating download urls even when case is locked. This endpoint will be removed in future versions.")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun createDownloadUrlByFilePathLockFree(
        @PathVariable caseCode: String,
        @Body @Valid requestDto: FilePathsRequestDto,
    ): List<PresignedUrlResponseDto> {
        val case = tryGetCaseIgnoreLock(caseCode)
        accessControlService.checkFilePathsRestriction(requestDto.filePaths)
        return caseFileService.makeDownloadUrlsByFilePaths(case, requestDto.filePaths).map {
            PresignedUrlResponseDto(
                uid = it.caseFile.uid,
                filePath = it.caseFile.key,
                status = it.caseFile.status,
                url = it.url,
                expiresIn = it.expiresIn
            )
        }
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Post("/{caseCode}/uploads/presigned-urls/lock-free")
    @Deprecated("Use /uploads/presigned-urls endpoint instead, which supports ignoreLock parameter to allow creating upload urls even when case is locked. This endpoint will be removed in future versions.")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.CREATED)
    open suspend fun createUploadLockFree(
        @PathVariable caseCode: String,
        @Body @Valid dto: FilePathsRequestDto,
    ): List<PresignedUrlResponseDto> {
        val case = tryGetCaseIgnoreLock(caseCode)
        accessControlService.checkFilePathsRestriction(dto.filePaths)
        return caseFileService.startFilesUploadLockFree(case, dto.filePaths).map {
            PresignedUrlResponseDto(
                uid = it.caseFile.uid,
                filePath = it.caseFile.key,
                status = it.caseFile.status,
                url = it.url,
                expiresIn = it.expiresIn
            )
        }
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Post("/{caseCode}/uploads/complete/lock-free")
    @Status(HttpStatus.NO_CONTENT)
    @Deprecated("Use /uploads/complete endpoint instead, which supports ignoreLock parameter to allow completing uploads even when case is locked. This endpoint will be removed in future versions.")
    open suspend fun completeUploadLockFree(
        @PathVariable caseCode: String,
        @Body @Valid dto: UploadsCompleteDto,
    ) {
        val case = tryGetCaseIgnoreLock(caseCode)
        caseFileService.checkFileUidsRestriction(case, dto.uids)
        val files = caseFileService.completeFilesUpload(case, dto.uids)
        // outside the main transaction, but runs updateAll inside with its own transaction
        caseFileService.extractAttributesForFilesAsync(files)
    }

    suspend fun tryGetCase(caseCode: String): Case {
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

    suspend fun tryGetCaseIgnoreLock(caseCode: String): Case {
        // skip lock check for read and new uploads operations
        accessControlService.checkCaseRestriction(caseCode)
        return caseService.findOneByCode(caseCode).orElseThrow {
            HttpStatusException(HttpStatus.NOT_FOUND, "Case with code $caseCode not found")
        }
    }
}