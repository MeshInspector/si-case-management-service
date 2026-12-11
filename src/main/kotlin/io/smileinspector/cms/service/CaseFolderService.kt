package io.smileinspector.cms.service

import io.micronaut.data.model.Pageable
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.cms.controller.external.FolderPath
import io.smileinspector.cms.dto.FolderContentsResponse
import io.smileinspector.cms.dto.FolderItemDto
import io.smileinspector.cms.dto.ZipFilesBackgroundJobStatusResponse
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseFile
import io.smileinspector.cms.entity.CaseFileStatus
import io.smileinspector.cms.repository.CaseFileRepository
import io.smileinspector.cms.repository.CaseRepository
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime

@Singleton
open class CaseFolderService(
    private val caseFileRepository: CaseFileRepository,
    private val accessControlService: AccessControlService,
    private val history: CaseHistoryService,
    private val caseRepository: CaseRepository,
    private val caseFileService: CaseFileService,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    open suspend fun listFolder(case: Case, rawPath: String?, pageable: Pageable): FolderContentsResponse {
        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to list folders for a case they cannot access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to view files")
        }
        val folderPath = FolderPath.normalize(rawPath)
        val prefix = FolderPath.likePrefix(folderPath)

        val subfolders = caseFileRepository.findSubfoldersWithStatus(case.id, folderPath, prefix)
        val subfolderCount = subfolders.size
        val fileCount = caseFileRepository.countImmediateFiles(case.id, folderPath)
        val total = subfolderCount + fileCount

        val size = pageable.size
        val page = pageable.number
        val windowStart = page.toLong() * size
        val windowEnd = windowStart + size

        val folderFrom = windowStart.coerceIn(0L, subfolderCount.toLong()).toInt()
        val folderTo = windowEnd.coerceIn(0L, subfolderCount.toLong()).toInt()
        val folderSlice = subfolders.subList(folderFrom, folderTo)

        val filesNeeded = size - folderSlice.size
        val fileOffset = (windowStart - subfolderCount).coerceAtLeast(0L)
        val fileSlice = if (filesNeeded > 0 && fileOffset < fileCount) {
            caseFileRepository.findImmediateFiles(case.id, folderPath, fileOffset.toInt(), filesNeeded)
        } else {
            emptyList()
        }

        val data = folderSlice.map { FolderItemDto.folder(folderPath, it) } +
            fileSlice.map { FolderItemDto.file(it) }

        val totalPages = if (size > 0) ((total + size - 1) / size).toInt() else 0
        return FolderContentsResponse(
            path = folderPath,
            data = data,
            totalCount = total,
            totalPages = totalPages,
            pageNumber = page,
            hasNext = windowEnd < total,
            hasPrev = page > 0,
        )
    }

    @Transactional
    open suspend fun deleteFolder(case: Case, rawPath: String?) {
        if (!accessControlService.canEditCase(case)) {
            logger.warn("User attempted to delete a folder for a case they cannot access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to delete folder")
        }
        val normalizedPath = FolderPath.normalize(rawPath)
        val files = caseFileRepository.findSubtreeFiles(case.id, FolderPath.likePrefix(normalizedPath))
        if (files.isEmpty()) return

        files.forEach { history.logFileDeleted(case, it.key, CaseFileStatus.valueOf(it.status)) }
        caseFileService.scheduleS3Deletion(case, files.map { CaseFile.getRemotePath(case, it.key) })
        caseFileRepository.deleteAllByCaseIdAndKeyIn(case.id, files.map { it.key })
        caseRepository.update(case.copy(updatedAt = OffsetDateTime.now()))
    }

    open suspend fun zipFolder(case: Case, rawPath: String?): ZipFilesBackgroundJobStatusResponse {
        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to zip a folder for a case they cannot access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to download folder")
        }
        val p = FolderPath.normalize(rawPath)
        val keys = caseFileRepository.findSubtreeFiles(case.id, FolderPath.likePrefix(p)).map { it.key }.toSet()
        return caseFileService.zipFilesInBackground(case, keys)
    }
}
