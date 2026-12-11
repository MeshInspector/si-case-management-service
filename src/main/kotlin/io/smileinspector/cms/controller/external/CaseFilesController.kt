package io.smileinspector.cms.controller.external

import io.micronaut.data.model.Pageable
import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.*
import io.micronaut.http.exceptions.HttpStatusException
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.cms.annotation.PermissionsAllowed
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.dto.FilePathsRequestDto
import io.smileinspector.cms.dto.LockStateDto
import io.smileinspector.cms.dto.MoveCaseFilesRequestDto
import io.smileinspector.cms.dto.PresignedUrlResponseDto
import io.smileinspector.cms.dto.UploadsCompleteDto
import io.smileinspector.cms.dto.UploadsCompleteExtendedDto
import io.smileinspector.cms.dto.ZipFilesBackgroundJobStatusResponse
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.dto.CaseFileListResponse
import io.smileinspector.cms.dto.CaseFileResponse
import io.smileinspector.cms.service.CaseFileService
import io.smileinspector.cms.service.CaseFilesRelocationService
import io.smileinspector.cms.service.CaseService
import io.smileinspector.cms.service.AccessControlService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import java.util.UUID

@Controller("/v1/cases")
@Tag(name = "Files")
@OpenAPIGroup("public", "private")
open class CaseFilesController(
    private val caseService: CaseService,
    private val caseFileService: CaseFileService,
    private val accessControlService: AccessControlService,
    private val caseFilesRelocationService: CaseFilesRelocationService,
) {
    @PermissionsAllowed(Permission.ACCOUNT_ADMIN, Permission.ROOT_ADMIN)
    @Post("/{caseCode}/files/move-to-region")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.ACCEPTED)
    open suspend fun moveFiles(
        @PathVariable caseCode: String,
        @Body @Valid dto: MoveCaseFilesRequestDto,
    ): LockStateDto {
        accessControlService.checkNotFileRestricted()
        return caseFilesRelocationService.move(tryGetCaseIgnoreLock(caseCode), dto.region)
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Post("/{caseCode}/uploads/presigned-urls")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.CREATED)
    open suspend fun createUpload(
        @PathVariable caseCode: String,
        @Body @Valid dto: FilePathsRequestDto,
        @QueryValue(defaultValue = "false") ignoreLock: Boolean = false,
        @QueryValue(defaultValue = "false") skipMirror: Boolean = false
    ): List<PresignedUrlResponseDto> {
        val case = if (ignoreLock) tryGetCaseIgnoreLock(caseCode) else tryGetCase(caseCode)
        accessControlService.checkFilePathsRestriction(dto.filePaths)

        val uploadResult = if (ignoreLock) {
            caseFileService.startFilesUploadLockFree(case, dto.filePaths, skipMirror)
        } else {
            caseFileService.startFilesUpload(case, dto.filePaths, skipMirror)
        }

        return uploadResult.map {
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
    @Post("/{caseCode}/uploads/complete-extended")
    @Status(HttpStatus.NO_CONTENT)
    open suspend fun completeUploadExtended(
        @PathVariable caseCode: String,
        @Body @Valid dto: UploadsCompleteExtendedDto,
        @QueryValue(defaultValue = "false") ignoreLock: Boolean = false
    ) {
        val case = if (ignoreLock) tryGetCaseIgnoreLock(caseCode) else tryGetCase(caseCode)
        caseFileService.checkFileUidsRestriction(case, dto.files.map { it.uid })
        caseFileService.completeFilesUploadExtended(case, dto.files)
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Post("/{caseCode}/uploads/complete")
    @Status(HttpStatus.NO_CONTENT)
    open suspend fun completeUpload(
        @PathVariable caseCode: String,
        @Body @Valid dto: UploadsCompleteDto,
        @QueryValue(defaultValue = "false") ignoreLock: Boolean = false
    ) {
        val case = if (ignoreLock) tryGetCaseIgnoreLock(caseCode) else tryGetCase(caseCode)
        caseFileService.checkFileUidsRestriction(case, dto.uids)
        val files = caseFileService.completeFilesUpload(case, dto.uids)
        // outside the main transaction, but runs updateAll inside with its own transaction
        caseFileService.extractAttributesForFilesAsync(files)
    }

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Get("/{caseCode}/files/{fileUid}/download-url")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun createDownloadUrl(
        @PathVariable caseCode: String,
        @PathVariable fileUid: UUID,
        @QueryValue(defaultValue = "false") ignoreLock: Boolean = false,
        @QueryValue(defaultValue = "false") skipMirror: Boolean = false
    ): PresignedUrlResponseDto {
        val case = if (ignoreLock) tryGetCaseIgnoreLock(caseCode) else tryGetCase(caseCode)
        val file = caseFileService.findOneByUid(case, fileUid).orElseThrow {
            HttpStatusException(HttpStatus.NOT_FOUND, "File with uid  $fileUid for case code $caseCode not found")
        }
        accessControlService.checkFilePathsRestriction(listOf(file.key))

        return caseFileService.makeDownloadUrl(case, file, skipMirror).let {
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
    @Post("/{caseCode}/files/download-url")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun createDownloadUrlByFilePath(
        @PathVariable caseCode: String,
        @Body @Valid requestDto: FilePathsRequestDto,
        @QueryValue(defaultValue = "false") ignoreLock: Boolean = false,
        @QueryValue(defaultValue = "false") skipMirror: Boolean = false
    ): List<PresignedUrlResponseDto> {
        val case = if (ignoreLock) tryGetCaseIgnoreLock(caseCode) else tryGetCase(caseCode)
        accessControlService.checkFilePathsRestriction(requestDto.filePaths)
        return caseFileService.makeDownloadUrlsByFilePaths(case, requestDto.filePaths, skipMirror).map {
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
    @Post("/{caseCode}/files/download-zip")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun createZipDownloadByFilePath(
        @PathVariable caseCode: String,
        @Body @Valid requestDto: FilePathsRequestDto,
    ): ZipFilesBackgroundJobStatusResponse {
        val case = tryGetCaseIgnoreLock(caseCode)
        accessControlService.checkFilePathsRestriction(requestDto.filePaths)
        return caseFileService.zipFilesInBackground(case, requestDto.filePaths)
    }

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Post("/{caseCode}/files/download-zip/all")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun createZipDownloadByFilePath(
        @PathVariable caseCode: String
    ): ZipFilesBackgroundJobStatusResponse {
        val case = tryGetCaseIgnoreLock(caseCode)
        accessControlService.checkNotFileRestricted()
        return caseFileService.findAllFilesAndZipInBackground(case)
    }

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Get("/{caseCode}/files/download-zip/{jobUid}")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun getZipDownloadStatusByJobUid(
        @PathVariable caseCode: String,
        @PathVariable jobUid: String,
    ): ZipFilesBackgroundJobStatusResponse {
        val case = tryGetCaseIgnoreLock(caseCode)
        return caseFileService.getZipFilesJobStatus(case, jobUid)
    }

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Get("/{caseCode}/files")
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun list(@PathVariable caseCode: String, @QueryValue searchTerm: String?, pageable: Pageable): CaseFileListResponse {
        val case = tryGetCaseIgnoreLock(caseCode)
        accessControlService.checkNotFileRestricted()
        return CaseFileListResponse.from(caseFileService.findAllByCase(case, searchTerm, pageable))
    }

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Post("/{caseCode}/files/by-file-path")
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    open suspend fun listByFilePath(
        @PathVariable caseCode: String,
        @Body @Valid requestDto: FilePathsRequestDto,
    ): List<CaseFileResponse> {
        val case = tryGetCaseIgnoreLock(caseCode)
        accessControlService.checkFilePathsRestriction(requestDto.filePaths)
        return caseFileService.listFilesByFilePaths(case, requestDto.filePaths).map { CaseFileResponse.from(it) }
    }

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Get("/{caseCode}/files/{fileUid}")
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun one(@PathVariable caseCode: String, @PathVariable fileUid: UUID): CaseFileResponse? {
        val case = tryGetCaseIgnoreLock(caseCode)
        val file = caseFileService.findOneByUid(case, fileUid).orElseThrow {
            HttpStatusException(HttpStatus.NOT_FOUND, "File with UID $fileUid not found for case $caseCode")
        }
        accessControlService.checkFilePathsRestriction(listOf(file.key))
        return CaseFileResponse.from(file)
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Delete("/{caseCode}/files/{fileUid}")
    @Consumes(MediaType.ALL)
    @Status(HttpStatus.NO_CONTENT)
    open suspend fun delete(@PathVariable caseCode: String, @PathVariable fileUid: UUID) {
        val case = tryGetCase(caseCode)
        caseFileService.checkFileUidsRestriction(case, listOf(fileUid))
        caseFileService.deleteFile(case, fileUid).orElseThrow {
            HttpStatusException(HttpStatus.NOT_FOUND, "File with UID $fileUid not found for case $caseCode")
        }
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Delete("/{caseCode}/files")
    @Consumes(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.NO_CONTENT)
    open suspend fun deleteByPaths(
        @PathVariable caseCode: String,
        @Body @Valid dto: FilePathsRequestDto
    ) {
        val case = tryGetCase(caseCode)

        val paths = dto.filePaths.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        accessControlService.checkFilePathsRestriction(paths)

        caseFileService.deleteFilesByPaths(case, paths)
        // Silently ignore files that don't exist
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
