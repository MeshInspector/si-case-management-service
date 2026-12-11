package io.smileinspector.cms.service

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.CapturingSlot
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import io.smileinspector.cms.client.UsersApiClient
import io.smileinspector.cms.client.dto.UserDto
import io.smileinspector.cms.dto.UploadCompleteFileDto
import io.smileinspector.cms.dto.CaseFilesDiffItemDto
import io.smileinspector.cms.dto.CaseFilesDiffRequestDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseFile
import io.smileinspector.cms.entity.CaseFileStatus
import io.smileinspector.cms.exceptions.FilesRequiresAdditionalInfoException
import io.smileinspector.cms.repository.CaseFileRepository
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.repository.PendingS3DeletionRepository
import io.smileinspector.cms.storage.ZipFileJobStorage
import io.smileinspector.cms.util.ZipFilesLambdaInvoker
import java.time.OffsetDateTime
import java.util.UUID

class CaseFileServiceTest : DescribeSpec({
    val caseFileRepository = mockk<CaseFileRepository>()
    val caseRepository = mockk<CaseRepository>()
    val storageService = mockk<StorageService>()
    val accessControlService = mockk<AccessControlService>()
    val usersApiClient = mockk<UsersApiClient>()
    val history = mockk<CaseHistoryService>()
    val backgroundTaskManager = mockk<BackgroundTaskManager>()
    val zipJobStorage = mockk<ZipFileJobStorage>()
    val zipFilesLambdaInvoker = mockk<ZipFilesLambdaInvoker>()
    val caseFileHelperService = mockk<CaseFileHelperService>()
    val pendingS3DeletionRepository = mockk<PendingS3DeletionRepository>(relaxed = true)

    val service = CaseFileService(
        caseFileRepository,
        storageService,
        accessControlService,
        history,
        backgroundTaskManager,
        zipJobStorage,
        zipFilesLambdaInvoker,
        caseFileHelperService,
        caseRepository,
        pendingS3DeletionRepository,
        mockk(relaxed = true),
    )

    coEvery { caseRepository.update(any()) } answers { firstArg() }

    fun case(): Case = Case(
        code = "CASE-1",
        patientFirstName = "John",
        patientLastName = "Doe",
    )

    describe("extractAttributesForFiles") {
        it("updates fileSize and checksum for all files and persists them") {
            val c = case()
            val testFile1 = CaseFile.from(c, "a.pdf")
            val testFile2 = CaseFile.from(c, "b.png")
            val info1 = FileInfo(100, "cs1")
            val info2 = FileInfo(200, "cs2")
            coEvery { storageService.getFileInfo(any(), testFile1.getRemotePath()) } returns info1
            coEvery { storageService.getFileInfo(any(), testFile2.getRemotePath()) } returns info2
            coEvery { caseFileHelperService.updateCaseFiles(any()) } returns Unit

            val captured: CapturingSlot<List<CaseFile>> = slot()
            coEvery { caseFileHelperService.updateCaseFiles(capture(captured)) } returns Unit

            val before = OffsetDateTime.now().minusSeconds(1)
            service.extractAttributesForFiles(listOf(testFile1, testFile2))

            captured.isCaptured shouldBe true
            val updated = captured.captured
            updated.size shouldBe 2
            val updatedFile1 = updated.first { it.key == testFile1.key }
            val updatedFile2 = updated.first { it.key == testFile2.key }
            updatedFile1.fileSize shouldBe 100
            updatedFile1.checksum shouldBe "cs1"
            updatedFile2.fileSize shouldBe 200
            updatedFile2.checksum shouldBe "cs2"
            updatedFile1.fileUpdatedAt shouldNotBe null
            updatedFile2.fileUpdatedAt shouldNotBe null
            updatedFile1.updatedAt.isAfter(before) shouldBe true
            updatedFile2.updatedAt.isAfter(before) shouldBe true
        }

        it("skips files that fail to read from storage and updates only successful ones") {
            val testCase = case()
            val testFile1 = CaseFile.from(testCase, "ok.pdf")
            val testFile2 = CaseFile.from(testCase, "bad.png")
            val testInfo1 = FileInfo(10, "ok")
            coEvery { storageService.getFileInfo(any(), testFile1.getRemotePath()) } returns testInfo1
            coEvery { storageService.getFileInfo(any(), testFile2.getRemotePath()) } throws RuntimeException("failed")
            val captured: CapturingSlot<List<CaseFile>> = slot()
            coEvery { caseFileHelperService.updateCaseFiles(capture(captured)) } returns Unit

            service.extractAttributesForFiles(listOf(testFile1, testFile2))

            val updatedFiles = captured.captured
            updatedFiles.size shouldBe 1
            updatedFiles[0].key shouldBe testFile1.key
            updatedFiles[0].fileSize shouldBe 10
            updatedFiles[0].checksum shouldBe "ok"
        }
    }
    
    describe("computeCasesDiff") {
        it("computes mixed diff across all branches with lastSyncTime") {
            val case = case()
            coEvery { accessControlService.canViewCase(case) } returns true
            val lastSync = OffsetDateTime.parse("2024-01-01T00:00:00Z")
            val server = listOf(
                CaseFile.from(case, "only-server-new.txt").copy(status = CaseFileStatus.UPLOADED, checksum = "s1", fileSize = 10, fileUpdatedAt = lastSync.plusDays(1)),
                CaseFile.from(case, "only-server-old.txt").copy(status = CaseFileStatus.UPLOADED, checksum = "s2", fileSize = 20, fileUpdatedAt = lastSync.minusDays(1)),
                CaseFile.from(case, "both-server-newer.txt").copy(status = CaseFileStatus.UPLOADED, checksum = "srv", fileSize = 30, fileUpdatedAt = lastSync.plusDays(2)),
                CaseFile.from(case, "both-client-newer.txt").copy(status = CaseFileStatus.UPLOADED, checksum = "srv2", fileSize = 40, fileUpdatedAt = lastSync.plusDays(1)),
                CaseFile.from(case, "both-equal.txt").copy(status = CaseFileStatus.UPLOADED, checksum = "eq", fileSize = 50, fileUpdatedAt = lastSync)
            )
            coEvery { caseFileRepository.findAllByCaseId(case.id) } returns server

            val client = listOf(
                CaseFilesDiffItemDto("only-client-new.txt", 1, "c1", lastSync.plusDays(1)),
                CaseFilesDiffItemDto("only-client-old.txt", 2, "c2", lastSync.minusDays(1)),
                CaseFilesDiffItemDto("both-server-newer.txt", 99, "client", lastSync.plusDays(1)),
                CaseFilesDiffItemDto("both-client-newer.txt", 444, "client2", lastSync.plusDays(3)),
                CaseFilesDiffItemDto("both-equal.txt", 50, "eq", lastSync)
            )
            coEvery { history.findLatestFileDeletions(case, setOf("only-client-new.txt", "only-client-old.txt")) } returns
                mapOf("only-client-old.txt" to lastSync.plusHours(1))
            val req = CaseFilesDiffRequestDto(clientFiles = client, lastSyncTime = lastSync)
            val resp = service.computeCasesDiff(case, req)

            resp.upload.toSet() shouldBe setOf("only-client-new.txt", "both-client-newer.txt")
            resp.download.toSet() shouldBe setOf("only-server-new.txt", "both-server-newer.txt")
            resp.deleteLocal.toSet() shouldBe setOf("only-client-old.txt")
            resp.deleteRemote.toSet() shouldBe setOf("only-server-old.txt")
        }

        it("without lastSyncTime uploads client-only and downloads server-only") {
            val case = case()
            coEvery { accessControlService.canViewCase(case) } returns true
            val server = listOf(
                CaseFile.from(case, "server1.txt").copy(status = CaseFileStatus.UPLOADED, checksum = "a", fileSize = 1, fileUpdatedAt = OffsetDateTime.parse("2024-01-01T00:00:00Z"))
            )
            coEvery { caseFileRepository.findAllByCaseId(case.id) } returns server
            val client = listOf(
                CaseFilesDiffItemDto("client1.txt", 1, "x", OffsetDateTime.parse("2024-01-02T00:00:00Z"))
            )
            val req = CaseFilesDiffRequestDto(clientFiles = client, lastSyncTime = null)
            val resp = service.computeCasesDiff(case, req)
            resp.upload.toSet() shouldBe setOf("client1.txt")
            resp.download.toSet() shouldBe setOf("server1.txt")
            resp.deleteLocal.toSet() shouldBe emptySet()
            resp.deleteRemote.toSet() shouldBe emptySet()
        }

        describe("client-only files with lastSyncTime") {
            val lastSync = OffsetDateTime.parse("2024-01-01T00:00:00Z")

            suspend fun diffOfClientOnlyFile(clientFileUpdatedAt: OffsetDateTime, deletedOnServerAt: OffsetDateTime?) =
                case().let { case ->
                    coEvery { accessControlService.canViewCase(case) } returns true
                    coEvery { caseFileRepository.findAllByCaseId(case.id) } returns emptyList()
                    coEvery { history.findLatestFileDeletions(case, setOf("export.stl")) } returns
                        listOfNotNull(deletedOnServerAt?.let { "export.stl" to it }).toMap()
                    val client = listOf(CaseFilesDiffItemDto("export.stl", 1, "c", clientFileUpdatedAt))
                    service.computeCasesDiff(case, CaseFilesDiffRequestDto(clientFiles = client, lastSyncTime = lastSync))
                }

            it("uploads a file never deleted on the server even if its timestamp is before lastSyncTime") {
                val resp = diffOfClientOnlyFile(lastSync.minusSeconds(45), deletedOnServerAt = null)
                resp.upload shouldBe listOf("export.stl")
                resp.deleteLocal shouldBe emptyList()
            }

            it("deletes locally a file deleted on the server after lastSyncTime") {
                val resp = diffOfClientOnlyFile(lastSync.minusDays(1), deletedOnServerAt = lastSync.plusHours(1))
                resp.deleteLocal shouldBe listOf("export.stl")
                resp.upload shouldBe emptyList()
            }

            it("uploads a file whose server deletion happened before lastSyncTime") {
                val resp = diffOfClientOnlyFile(lastSync.minusDays(1), deletedOnServerAt = lastSync.minusHours(1))
                resp.upload shouldBe listOf("export.stl")
                resp.deleteLocal shouldBe emptyList()
            }

            it("uploads a file changed on the client after its server deletion") {
                val resp = diffOfClientOnlyFile(lastSync.plusHours(2), deletedOnServerAt = lastSync.plusHours(1))
                resp.upload shouldBe listOf("export.stl")
                resp.deleteLocal shouldBe emptyList()
            }
        }

        it("returns pending when server file is PENDING") {
            val case = case()
            coEvery { accessControlService.canViewCase(case) } returns true
            val server = listOf(
                CaseFile.from(case, "p1.txt").copy(status = CaseFileStatus.PENDING)
            )
            coEvery { caseFileRepository.findAllByCaseId(case.id) } returns server
            val req = CaseFilesDiffRequestDto(clientFiles = emptyList(), lastSyncTime = OffsetDateTime.now())
            val resp = service.computeCasesDiff(case, req)
            resp.upload.toSet() shouldBe emptySet()
            resp.download.toSet() shouldBe emptySet()
            resp.pending.toSet() shouldBe setOf("p1.txt")
            resp.deleteLocal.toSet() shouldBe emptySet()
            resp.deleteRemote.toSet() shouldBe emptySet()
        }

        it("throws FilesRequiresAdditionalInfoException when server file is missing metadata") {
            val case = case()
            coEvery { accessControlService.canViewCase(case) } returns true
            val serverFile1 = CaseFile.from(case, "m1.txt").copy(status = CaseFileStatus.UPLOADED, checksum = null, fileSize = 10, fileUpdatedAt = OffsetDateTime.now())
            val serverFile2 = CaseFile.from(case, "m2.txt").copy(status = CaseFileStatus.UPLOADED, checksum = "c", fileSize = null, fileUpdatedAt = OffsetDateTime.now())
            val serverFile3 = CaseFile.from(case, "m3.txt").copy(status = CaseFileStatus.UPLOADED, checksum = "c", fileSize = 1, fileUpdatedAt = null)
            coEvery { caseFileRepository.findAllByCaseId(case.id) } returns listOf(serverFile1, serverFile2, serverFile3)
            val req = CaseFilesDiffRequestDto(clientFiles = emptyList(), lastSyncTime = OffsetDateTime.now())
            val ex = shouldThrow<FilesRequiresAdditionalInfoException> {
                service.computeCasesDiff(case, req)
            }
            ex.keys.toSet() shouldBe setOf("m1.txt", "m2.txt", "m3.txt")
        }
    }
    
    describe("completeFilesUploadExtended") {
        it("returns empty when no files provided and does nothing") {
            val testCase = case()
            coEvery { accessControlService.canEditCase(testCase) } returns true
            val result = service.completeFilesUploadExtended(testCase, emptyList())
            result.size shouldBe 0
            coVerify(exactly = 0) { caseFileRepository.findAllByCaseIdAndUidIn(any(), any()) }
            coVerify(exactly = 0) { caseFileRepository.updateAll(any<List<CaseFile>>()) }
        }

        it("updates files with provided attributes and logs history") {
            val testCase = case()
            coEvery { accessControlService.canEditCase(testCase) } returns true
            val uid1 = UUID.randomUUID()
            val uid2 = UUID.randomUUID()
            val original1 = CaseFile.from(testCase, "x.pdf").copy(uid = uid1, status = CaseFileStatus.PENDING)
            val original2 = CaseFile.from(testCase, "y.png").copy(uid = uid2, status = CaseFileStatus.PENDING)
            coEvery { caseFileRepository.findAllByCaseIdAndUidIn(testCase.id, setOf(uid1, uid2)) } returns listOf(original1, original2)
            val user = UserDto("A","B","test@example.com", UUID.randomUUID(), "acc","ab")
            coEvery { usersApiClient.getCurrentUser() } returns user
            coEvery { history.logFilesUploaded(testCase, listOf(original1, original2)) } returns Unit
            val slotUpdated: CapturingSlot<List<CaseFile>> = slot()
            coEvery { caseFileRepository.updateAll(capture(slotUpdated)) } answers { slotUpdated.captured }

            val filesDtos = listOf(
                UploadCompleteFileDto(uid1, 111, "c1"),
                UploadCompleteFileDto(uid2, 222, "c2"),
            )
            val result = service.completeFilesUploadExtended(testCase, filesDtos)

            result.size shouldBe 2
            val resultFile1 = result.first { it.uid == uid1 }
            val resultFile2 = result.first { it.uid == uid2 }
            resultFile1.status shouldBe CaseFileStatus.UPLOADED
            resultFile2.status shouldBe CaseFileStatus.UPLOADED
            resultFile1.fileSize shouldBe 111
            resultFile1.checksum shouldBe "c1"
            resultFile2.fileSize shouldBe 222
            resultFile2.checksum shouldBe "c2"
            resultFile1.fileUpdatedAt shouldNotBe null
            resultFile2.fileUpdatedAt shouldNotBe null
            coVerify(exactly = 1) { history.logFilesUploaded(testCase, listOf(original1, original2)) }
        }

        it("ignores uids not found in repository and updates only existing ones") {
            val testCase = case()
            coEvery { accessControlService.canEditCase(testCase) } returns true
            val uid1 = UUID.randomUUID()
            val uidMissing = UUID.randomUUID()
            val original1 = CaseFile.from(testCase, "only.pdf").copy(uid = uid1)
            coEvery { caseFileRepository.findAllByCaseIdAndUidIn(testCase.id, setOf(uid1, uidMissing)) } returns listOf(original1)
            val user = UserDto("A","B","test@example.com", UUID.randomUUID(), "acc","ab")
            coEvery { usersApiClient.getCurrentUser() } returns user
            coEvery { history.logFilesUploaded(testCase, listOf(original1)) } returns Unit
            val slotUpdated: CapturingSlot<List<CaseFile>> = slot()
            coEvery { caseFileRepository.updateAll(capture(slotUpdated)) } answers { slotUpdated.captured }

            val fileDtos = listOf(
                UploadCompleteFileDto(uid1, 10, "ok"),
                UploadCompleteFileDto(uidMissing, 99, "na"),
            )
            val result = service.completeFilesUploadExtended(testCase, fileDtos)

            result.size shouldBe 1
            result[0].uid shouldBe uid1
            result[0].fileSize shouldBe 10
            result[0].checksum shouldBe "ok"
            coVerify(exactly = 1) { history.logFilesUploaded(testCase, listOf(original1)) }
        }
    }

    describe("deletes go through the S3 outbox, not direct S3") {
        it("deleteFilesByPaths queues each file to the outbox and never deletes from S3 directly") {
            val c = case()
            coEvery { storageService.regionOf(c) } returns "eu-central-1"
            val f1 = CaseFile.from(c, "a.pdf")
            val f2 = CaseFile.from(c, "dir/b.pdf")
            coEvery { accessControlService.canEditCase(any()) } returns true
            coEvery { caseFileRepository.findKeysMatchingPaths(eq(c.id), any(), any()) } returns listOf("a.pdf", "dir/b.pdf")
            coEvery { caseFileRepository.findAllByCaseIdAndKeyIn(eq(c.id), any()) } returns listOf(f1, f2)
            coEvery { history.logFileDeleted(any(), any(), any()) } returns Unit
            coEvery { caseFileRepository.deleteAllByCaseIdAndKeyIn(any(), any()) } returns Unit
            val saved = mutableListOf<io.smileinspector.cms.entity.PendingS3Deletion>()
            coEvery { pendingS3DeletionRepository.save(capture(saved)) } answers { firstArg() }

            service.deleteFilesByPaths(c, listOf("a.pdf", "dir/b.pdf"))

            saved.map { it.s3Key }.sorted() shouldBe listOf("CASE-1/a.pdf", "CASE-1/dir/b.pdf")
            saved.map { it.region }.distinct() shouldBe listOf("eu-central-1")
            coVerify(exactly = 0) { storageService.deleteFiles(any(), any()) }
        }

        it("deleteFile queues the file to the outbox and never deletes from S3 directly") {
            val c = case()
            coEvery { storageService.regionOf(c) } returns null
            val f = CaseFile.from(c, "x.pdf")
            coEvery { accessControlService.canEditCase(any()) } returns true
            coEvery { caseFileRepository.findOneByCaseIdAndUid(c.id, f.uid) } returns java.util.Optional.of(f)
            coEvery { history.logFileDeleted(any(), any(), any()) } returns Unit
            coEvery { caseFileRepository.delete(f) } returns 1
            val saved = io.mockk.slot<io.smileinspector.cms.entity.PendingS3Deletion>()
            coEvery { pendingS3DeletionRepository.save(capture(saved)) } answers { firstArg() }

            service.deleteFile(c, f.uid)

            saved.captured.s3Key shouldBe "CASE-1/x.pdf"
            coVerify(exactly = 0) { storageService.deleteFile(any(), any()) }
        }
    }
})
