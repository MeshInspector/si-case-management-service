package io.smileinspector.cms.service

import io.micronaut.core.propagation.PropagatedContext
import io.micronaut.data.model.Page
import io.micronaut.data.model.Pageable
import io.micronaut.http.HttpRequest
import io.micronaut.http.context.ServerHttpRequestContext
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.cms.controller.external.FolderPath
import io.smileinspector.cms.dto.CaseFileWithUrlDto
import io.smileinspector.cms.dto.CaseFilesDiffItemDto
import io.smileinspector.cms.dto.CaseFilesDiffRequestDto
import io.smileinspector.cms.dto.CaseFilesDiffResponseDto
import io.smileinspector.cms.dto.UploadCompleteFileDto
import io.smileinspector.cms.dto.ZipFileDownloadRequest
import io.smileinspector.cms.dto.ZipFilesBackgroundJobStatusResponse
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseFile
import io.smileinspector.cms.entity.CaseFileStatus
import io.smileinspector.cms.entity.PendingS3Deletion
import io.smileinspector.cms.event.DomainEventPublisher
import io.smileinspector.cms.exceptions.FilesRequiresAdditionalInfoException
import io.smileinspector.cms.repository.CaseFileRepository
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.repository.PendingS3DeletionRepository
import io.smileinspector.cms.storage.ZIP_FILE_JOB_COMPLETED
import io.smileinspector.cms.storage.ZIP_FILE_JOB_IN_PROGRESS
import io.smileinspector.cms.storage.ZipFileJobStorage
import io.smileinspector.cms.util.ZipFilesLambdaInvoker
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Optional
import java.util.UUID

private val NO_MATCH = listOf("")

@Singleton
open class CaseFileService(
    private val caseFileRepository: CaseFileRepository,
    private val storageService: StorageService,
    private val accessControlService: AccessControlService,
    private val history: CaseHistoryService,
    private val backgroundTaskManager: BackgroundTaskManager,
    private val zipFileJobStorage: ZipFileJobStorage,
    private val zipFilesLambdaInvoker: ZipFilesLambdaInvoker,
    private val caseFileHelperService: CaseFileHelperService,
    private val caseRepository: CaseRepository,
    private val pendingS3DeletionRepository: PendingS3DeletionRepository,
    private val domainEvents: DomainEventPublisher,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    open suspend fun computeCasesDiff(case: Case,
                                      caseFilesDiffRequestDto: CaseFilesDiffRequestDto
    ): CaseFilesDiffResponseDto {
        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to diff files for a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to diff files for case ${case.code}")
        }
        val allFilesInCase = caseFileRepository.findAllByCaseId(case.id)
        val (pendingFiles, serverFiles) = allFilesInCase.partition { it.status == CaseFileStatus.PENDING }
        val responseDto = MutableCaseFilesDiffResponseDto(pendingRemote = pendingFiles.map { it.key })
        val missingAdditionalInfoFiles = serverFiles.filter {
            it.fileSize == null || it.checksum == null || it.fileUpdatedAt == null
        }.map { it.key }

        if (missingAdditionalInfoFiles.isNotEmpty()) throw FilesRequiresAdditionalInfoException(missingAdditionalInfoFiles)

        val serverByKey = serverFiles.associateBy { it.key }
        val clientByKey = caseFilesDiffRequestDto.clientFiles.associateBy { it.key }

        val allKeys: Set<String> = serverByKey.keys + clientByKey.keys

        val lastSyncOnClient = caseFilesDiffRequestDto.lastSyncTime
        val clientOnlyKeys = clientByKey.keys - serverByKey.keys
        val deletedOnServerAt =
            if (lastSyncOnClient == null || clientOnlyKeys.isEmpty()) emptyMap()
            else history.findLatestFileDeletions(case, clientOnlyKeys)

        for (key in allKeys) {
            val fileFromServer = serverByKey[key]
            val fileFromClient = clientByKey[key]
            if (fileFromServer == null && fileFromClient != null) {
                processFileExistsOnlyOnClient(lastSyncOnClient, fileFromClient, deletedOnServerAt[key], responseDto)
            } else if (fileFromServer != null && fileFromClient == null) {
                processFileExistsOnlyOnServer(lastSyncOnClient, fileFromServer, responseDto)
            } else if ( fileFromServer != null && fileFromClient != null) {
                processFilesExistOnBothSides(fileFromServer, fileFromClient, responseDto)
            }
        }

        return CaseFilesDiffResponseDto(
            upload = responseDto.upload,
            download = responseDto.download,
            deleteLocal = responseDto.deleteLocal,
            deleteRemote = responseDto.deleteRemote,
            pending = responseDto.pendingRemote,
            syncReferenceTime = Instant.now().toString() // ISO 8106
        )
    }

    private fun processFilesExistOnBothSides(
        fileFromServer: CaseFile,
        fileFromClient: CaseFilesDiffItemDto,
        responseDto: MutableCaseFilesDiffResponseDto
    ) {
        if (fileFromServer.fileSize != fileFromClient.fileSize
            || fileFromServer.checksum != fileFromClient.checksum
        ) {
            require(fileFromServer.fileUpdatedAt != null && fileFromClient.fileUpdatedAt != null) { "fileUpdatedAt fields should be checked before" }
            // We skip lastSyncOnClient == null here because we treat it as an impossible case (file exists on both sides)
            if (fileFromServer.fileUpdatedAt > fileFromClient.fileUpdatedAt) {
                responseDto.download += fileFromServer.key
            } else if (fileFromServer.fileUpdatedAt < fileFromClient.fileUpdatedAt) {
                responseDto.upload += fileFromClient.key
            }
        }
    }

    private fun processFileExistsOnlyOnServer(
        lastSyncOnClient: OffsetDateTime?,
        fileFromServer: CaseFile,
        responseDto: MutableCaseFilesDiffResponseDto
    ) {
        if (lastSyncOnClient != null) { // Case has been synced before
            if (lastSyncOnClient < fileFromServer.fileUpdatedAt) {
                responseDto.download += fileFromServer.key // file has been added on the server since the last sync (of the current user)
            } else {
                responseDto.deleteRemote += fileFromServer.key // File has been removed on the current client since the last sync
            }
        } else { // No last sync time, so all files from the server should be downloaded
            responseDto.download += fileFromServer.key
        }
    }

    private fun processFileExistsOnlyOnClient(
        lastSyncOnClient: OffsetDateTime?,
        fileFromClient: CaseFilesDiffItemDto,
        deletedOnServerAt: OffsetDateTime?,
        responseDto: MutableCaseFilesDiffResponseDto
    ) {
        val deletedAfterLastSyncAndClientChange = lastSyncOnClient != null && deletedOnServerAt != null &&
            deletedOnServerAt > lastSyncOnClient && deletedOnServerAt >= fileFromClient.fileUpdatedAt
        if (deletedAfterLastSyncAndClientChange) {
            responseDto.deleteLocal += fileFromClient.key
        } else {
            responseDto.upload += fileFromClient.key
        }
    }

    open suspend fun findAllByCase(case: Case, searchTerm: String?, pageable: Pageable): Page<CaseFile> {
        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to view files for a case they do not have permission to access.")
            throw IllegalAccessException("Insufficient permissions to view files")
        }
        val trimmedSearchTerm = searchTerm?.trim()
        return if (trimmedSearchTerm.isNullOrBlank()) {
            caseFileRepository.findAllByCaseId(case.id, pageable)
        } else {
            caseFileRepository.findByCaseIdAndKeyContainsIgnoreCase(case.id, trimmedSearchTerm, pageable)
        }
    }

    open suspend fun findOneByUid(case: Case, uid: UUID): Optional<CaseFile> {
        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to view a file for a case they do not have permission to access.")
            throw IllegalAccessException("Insufficient permissions to view files")
        }

        return caseFileRepository.findOneByCaseIdAndUid(case.id, uid)
    }

    open suspend fun checkFileUidsRestriction(case: Case, uids: Collection<UUID>) {
        if (!accessControlService.isFileRestricted() || uids.isEmpty()) return
        val files = caseFileRepository.findAllByCaseIdAndUidIn(case.id, uids)
        accessControlService.checkFilePathsRestriction(files.map { it.key })
    }

    private suspend fun getOrCreateFile(case: Case, key: String): CaseFile {
        caseFileRepository.insertIfAbsent(case.id, key)
        return caseFileRepository.findByCaseIdAndKey(case.id, key).orElseThrow {
            IllegalStateException(
                "Failed to create file '$key' for case ${case.code}"
            )
        }
    }

    @Transactional
    open suspend fun startFilesUpload(case: Case, filePaths: Set<String>, skipMirror: Boolean = false): List<CaseFileWithUrlDto> {
        if (!accessControlService.canEditCase(case)) {
            logger.warn("User attempted to upload files for a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to upload files for case ${case.code}")
        }

        return filePaths.map {
            val file = getOrCreateFile(case, it)
            val uploadUrl = storageService.makeUploadUrl(case, file.getRemotePath(), skipMirror)

            if (file.status == CaseFileStatus.UPLOADED) {
                file.status = CaseFileStatus.REUPLOAD
                caseFileRepository.update(file)
            }

            CaseFileWithUrlDto(caseFile = file, url = uploadUrl.url, expiresIn = uploadUrl.expiresIn)
        }
    }

    @Transactional
    open suspend fun startFilesUploadLockFree(case: Case, filePaths: Set<String>, skipMirror: Boolean = false): List<CaseFileWithUrlDto> {
        if (!accessControlService.canEditCase(case)) {
            logger.warn("User attempted to upload files for a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to upload files for case ${case.code}")
        }
        val lockState = accessControlService.getLockState(case)
        if (lockState.isLocked || lockState.isSyncing) {
            val existingFiles = caseFileRepository.findAllByCaseIdAndKeyIn(case.id, filePaths)
            if (existingFiles.isNotEmpty()) {
                val existingPaths = existingFiles.map { it.key }.toSet()
                logger.warn("Attempted to upload existing files in lock-free mode. Case code: ${case.code}, existing paths: $existingPaths")
                throw IllegalArgumentException(
                    "Cannot upload files that already exist. Existing file paths: ${existingPaths.joinToString(", ")}"
                )
            }
        }

        return filePaths.map {
            val file = getOrCreateFile(case, it)
            val uploadUrl = storageService.makeUploadUrl(case, file.getRemotePath(), skipMirror)

            CaseFileWithUrlDto(caseFile = file, url = uploadUrl.url, expiresIn = uploadUrl.expiresIn)
        }
    }

    @Transactional
    open suspend fun makeDownloadUrlsByFilePaths(case: Case, filePaths: Set<String>, skipMirror: Boolean = false): List<CaseFileWithUrlDto> {
        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to download files for a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to download files for case ${case.code}")
        }

        val keys = expandFolderPaths(case, filePaths)
        return caseFileRepository.findAllByCaseIdAndKeyIn(caseId = case.id, keys)
            .also { foundFiles ->
                val foundPaths = foundFiles.map { it.key }.toSet()
                val missingPaths = keys - foundPaths
                missingPaths.forEach { path ->
                    logger.debug("File not found for download: $path in case ${case.code}")
                }
            }
            .filter { file ->
                if (file.status == CaseFileStatus.PENDING) {
                    logger.debug("File not uploaded yet, skipping download URL: ${file.key} in case ${case.code}, status: ${file.status}")
                    false
                } else true
            }
            .map {
                val downloadUrl = storageService.makeDownloadUrl(it.case, it.getRemotePath(), skipMirror)
                CaseFileWithUrlDto(caseFile = it, url = downloadUrl.url, expiresIn = downloadUrl.expiresIn)
            }
    }

    private suspend fun expandFolderPaths(case: Case, paths: Collection<String>): Set<String> {
        val cleanedPaths = paths.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanedPaths.isEmpty()) return emptySet()

        val filePaths = cleanedPaths.filterNot { it.endsWith("/") }
        val folderPaths = cleanedPaths.filter { it.endsWith("/") }.map { FolderPath.likePrefix(it) }

        return caseFileRepository.findKeysMatchingPaths(
            caseId = case.id,
            filePaths = filePaths.ifEmpty { NO_MATCH }.toTypedArray(),
            folderPaths = folderPaths.ifEmpty { NO_MATCH }.toTypedArray(),
        ).toSet()
    }

    @Transactional
    open suspend fun listFilesByFilePaths(case: Case, filePaths: Collection<String>?): List<CaseFile> {
        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to view a file for a case they do not have permission to access.")
            throw IllegalAccessException("Insufficient permissions to view files")
        }

        if (filePaths.isNullOrEmpty()) {
            return emptyList()
        }

        return caseFileRepository.findAllByCaseIdAndKeyIn(case.id, filePaths)
    }

    @Transactional
    open suspend fun makeDownloadUrl(case: Case, file: CaseFile, skipMirror: Boolean = false): CaseFileWithUrlDto {
        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to view a file for a case they do not have permission to access.")
            throw IllegalAccessException("Insufficient permissions to view files")
        }
        val downloadUrl = storageService.makeDownloadUrl(case, file.getRemotePath(), skipMirror)

        return CaseFileWithUrlDto(caseFile = file, url = downloadUrl.url, expiresIn = downloadUrl.expiresIn)
    }

    open suspend fun findAllFilesAndZipInBackground(case: Case): ZipFilesBackgroundJobStatusResponse {
        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to view a file for a case they do not have permission to access.")
            throw IllegalAccessException("Insufficient permissions to view files")
        }
        return zipFilesInBackgroundNoCheck(case, caseFileRepository.findAllByCaseId(case.id).map { it.key }.toSet())
    }

    open suspend fun runZipFileAsync(
        jobUid: String,
        region: String?,
        filePaths: Set<String>
    ) {
        try {
            val outputKey = "zip-files/$jobUid/archive.zip"
            val response = zipFilesLambdaInvoker.invokeZipFilesLambda(ZipFileDownloadRequest(filePaths, outputKey, region))

            zipFileJobStorage.markJobAsCompleted(jobUid, response.key)
            logger.info("Zip job completed: jobUid={}, key={}", jobUid, response.key)
        } catch (t: Throwable) {
            logger.error("Zip job failed: jobUid={}", jobUid, t)
            zipFileJobStorage.markJobAsFailed(jobUid, t.message ?: "Unknown error")
        }
    }

    private suspend fun zipFilesInBackgroundNoCheck(case: Case, filePaths: Set<String>): ZipFilesBackgroundJobStatusResponse {
        val jobUid = UUID.randomUUID().toString()
        zipFileJobStorage.createInProgressJob(jobUid)

        val request = ServerHttpRequestContext.get<HttpRequest<*>>()
        val pc = PropagatedContext.getOrEmpty().let { base ->
            if (request != null) base.plus(ServerHttpRequestContext(request)) else base
        }
        val region = storageService.regionOf(case)
        backgroundTaskManager.runBackground {
            pc.propagate().use {
                runZipFileAsync(jobUid, region, filePaths.map { CaseFile.getRemotePath(case, it) }.toSet())
            }
        }

        return ZipFilesBackgroundJobStatusResponse(jobUid = jobUid, status = ZIP_FILE_JOB_IN_PROGRESS, zipPresignedUrl = null)
    }

    open suspend fun zipFilesInBackground(case: Case, filePaths: Set<String>): ZipFilesBackgroundJobStatusResponse {
        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to run zip background job for a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to run zip background job for case ${case.code}")
        }
        return zipFilesInBackgroundNoCheck(case, expandFolderPaths(case, filePaths))
    }

    @Transactional
    open suspend fun getZipFilesJobStatus(case: Case, jobUid: String): ZipFilesBackgroundJobStatusResponse {
        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to get zip job status for a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to get zip job status for case ${case.code}")
        }

        val jobStatus = zipFileJobStorage.getZipDownloadStatus(jobUid)
        val status = jobStatus.status
        val zipFileKey = jobStatus.zipFileKey
        if (status == ZIP_FILE_JOB_COMPLETED && !zipFileKey.isNullOrBlank()) {
            val presigned = storageService.makeDownloadUrl(case, zipFileKey)
            return ZipFilesBackgroundJobStatusResponse(jobUid = jobUid, status = status, zipPresignedUrl = presigned.url)
        }

        return ZipFilesBackgroundJobStatusResponse(jobUid = jobUid, status = status, zipPresignedUrl = null, error = jobStatus.error)
    }

    @Transactional
    open suspend fun completeFilesUploadExtended(case: Case, filesDtos: List<UploadCompleteFileDto>): List<CaseFile> {
        if (!accessControlService.canEditCase(case)) {
            logger.warn("User attempted to complete file upload for a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to complete files upload for case ${case.code}")
        }
        if (filesDtos.isEmpty()) {
            return emptyList()
        }
        val filesMap = filesDtos.associateBy { it.uid }
        val files = caseFileRepository.findAllByCaseIdAndUidIn(case.id, filesMap.keys)
        val now = OffsetDateTime.now()
        val updatedFiles = files.map {
            it.copy(status = CaseFileStatus.UPLOADED,
                updatedAt = now,
                fileUpdatedAt = now,
                fileSize = filesMap[it.uid]?.fileSize,
                checksum = filesMap[it.uid]?.checksum,
            )

        }

        history.logFilesUploaded(case, files)
        caseRepository.update(case.copy(updatedAt = OffsetDateTime.now()))
        if (files.isNotEmpty()) {
            domainEvents.caseFilesChanged(case)
        }
        return caseFileRepository.updateAll(updatedFiles)
    }

    @Transactional
    open suspend fun completeFilesUpload(case: Case, fileUids: List<UUID>): List<CaseFile> {
        if (!accessControlService.canEditCase(case)) {
            logger.warn("User attempted to complete file upload for a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to complete files upload for case ${case.code}")
        }

        if (fileUids.isEmpty()) { return emptyList() }

        val files = caseFileRepository.findAllByCaseIdAndUidIn(case.id, fileUids)
        val now = OffsetDateTime.now()
        val filesToUpdate = files.map {
            it.copy(status = CaseFileStatus.UPLOADED,
                updatedAt = now,
                fileUpdatedAt = now)
        }

        history.logFilesUploaded(case, files)
        caseRepository.update(case.copy(updatedAt = OffsetDateTime.now()))
        if (files.isNotEmpty()) {
            domainEvents.caseFilesChanged(case)
        }
        return caseFileRepository.updateAll(filesToUpdate)
    }

    open suspend fun extractAttributesForFilesAsync(files: List<CaseFile>) {
        backgroundTaskManager.runBackground { extractAttributesForFiles(files) }
    }

    suspend fun extractAttributesForFiles(files: List<CaseFile>) {
        val filesToUpdate = files.mapNotNull {
            try {
                val fileInfo = storageService.getFileInfo(it.case, it.getRemotePath())
                val now = OffsetDateTime.now()
                it.copy(
                    updatedAt = now,
                    fileUpdatedAt = now,
                    fileSize = fileInfo.fileSize,
                    checksum = fileInfo.checksum,
                )
            } catch (e: Exception) {
                logger.warn("Failed to extract attributes from S3 for file: ${it.key}, error: ${e.message}", e)
                null
            }
        }
        caseFileHelperService.updateCaseFiles(filesToUpdate)
        logger.info("Extracted attributes for (${filesToUpdate.joinToString(", ") { "key=${it.key}, checksum=${it.checksum}, fileSize=${it.fileSize}" }}}) files")
    }

    @Transactional
    open suspend fun deleteFilesByPaths(case: Case, paths: List<String>) {
        if (!accessControlService.canEditCase(case)) {
            logger.warn("User attempted to delete a file for a case they do not have permission to access.")
            throw IllegalAccessException("Insufficient permissions to delete file")
        }
        if (paths.isEmpty()) return

        val files = caseFileRepository.findAllByCaseIdAndKeyIn(case.id, expandFolderPaths(case, paths))
        if (files.isEmpty()) return

        for (file in files) {
            history.logFileDeleted(case, file.key, file.status)
        }
        scheduleS3Deletion(case, files.map { it.getRemotePath() })

        caseFileRepository.deleteAllByCaseIdAndKeyIn(case.id, files.map { it.key })
        caseRepository.update(case.copy(updatedAt = OffsetDateTime.now()))
    }


    @Transactional
    open suspend fun deleteFile(case: Case, uid: UUID): Optional<CaseFile> {
        if (!accessControlService.canEditCase(case)) {
            logger.warn("User attempted to delete a file for a case they do not have permission to access.")
            throw IllegalAccessException("Insufficient permissions to delete file")
        }

        val file = caseFileRepository.findOneByCaseIdAndUid(case.id, uid)
        if (file.isPresent) {
            val caseFile = file.get()

            history.logFileDeleted(case, caseFile.key, caseFile.status)
            scheduleS3Deletion(case, listOf(caseFile.getRemotePath()))
            caseFileRepository.delete(caseFile)
            caseRepository.update(case.copy(updatedAt = OffsetDateTime.now()))
        }
        return file
    }

    open suspend fun scheduleS3Deletion(case: Case, remotePaths: List<String>) {
        val region = storageService.regionOf(case)
        remotePaths.forEach {
            pendingS3DeletionRepository.save(PendingS3Deletion(s3Key = it, accountUid = case.accountUid, region = region))
        }
    }
}

class MutableCaseFilesDiffResponseDto(
    val pendingRemote: List<String>,
    val upload: MutableList<String> = mutableListOf(),
    val download: MutableList<String> = mutableListOf(),
    val deleteLocal: MutableList<String> = mutableListOf(),
    val deleteRemote: MutableList<String> = mutableListOf(),
)
