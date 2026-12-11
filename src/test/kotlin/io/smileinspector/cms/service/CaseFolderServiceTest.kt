package io.smileinspector.cms.service

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.micronaut.data.model.Pageable
import io.mockk.coEvery
import io.mockk.mockk
import io.smileinspector.cms.dto.FolderItemType
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.projection.FolderFileProjection
import io.smileinspector.cms.projection.SubfolderStatusProjection
import io.smileinspector.cms.projection.SubtreeFileProjection
import io.smileinspector.cms.repository.CaseFileRepository
import io.smileinspector.cms.repository.CaseRepository
import java.time.OffsetDateTime
import java.util.UUID

class CaseFolderServiceTest : DescribeSpec({
    val caseFileRepository = mockk<CaseFileRepository>()
    val accessControlService = mockk<AccessControlService>()
    val history = mockk<CaseHistoryService>()
    val caseRepository = mockk<CaseRepository>()
    val caseFileService = mockk<CaseFileService>()
    val service = CaseFolderService(
        caseFileRepository, accessControlService,
        history, caseRepository, caseFileService,
    )

    val case = Case(id = 1, code = "CASE-1", patientFirstName = "J", patientLastName = "D")

    beforeTest {
        io.mockk.clearAllMocks()
        coEvery { accessControlService.canViewCase(any()) } returns true
    }

    fun sub(name: String) = SubfolderStatusProjection(name, "UPLOADED")
    fun file(key: String) = FolderFileProjection(
        UUID.randomUUID(), key, "UPLOADED", 1L, OffsetDateTime.now(), OffsetDateTime.now()
    )

    describe("listFolder merge") {
        it("first page lists folders then files") {
            coEvery { caseFileRepository.findSubfoldersWithStatus(1, "", "%") } returns
                listOf(sub("a"), sub("b"), sub("c"))
            coEvery { caseFileRepository.countImmediateFiles(1, "") } returns 5L
            coEvery { caseFileRepository.findImmediateFiles(1, "", 0, 1) } returns listOf(file("f0.txt"))

            val res = service.listFolder(case, null, Pageable.from(0, 4))

            res.totalCount shouldBe 8L
            res.totalPages shouldBe 2
            res.hasNext shouldBe true
            res.hasPrev shouldBe false
            res.data.map { it.type } shouldBe listOf(
                FolderItemType.FOLDER, FolderItemType.FOLDER, FolderItemType.FOLDER, FolderItemType.FILE
            )
            res.data.first().path shouldBe "a/"
        }

        it("second page is files only with offset shifted by subfolder count") {
            coEvery { caseFileRepository.findSubfoldersWithStatus(1, "", "%") } returns
                listOf(sub("a"), sub("b"), sub("c"))
            coEvery { caseFileRepository.countImmediateFiles(1, "") } returns 5L
            coEvery { caseFileRepository.findImmediateFiles(1, "", 1, 4) } returns
                listOf(file("f1.txt"), file("f2.txt"), file("f3.txt"), file("f4.txt"))

            val res = service.listFolder(case, null, Pageable.from(1, 4))

            res.data.size shouldBe 4
            res.data.all { it.type == FolderItemType.FILE } shouldBe true
            res.hasNext shouldBe false
            res.hasPrev shouldBe true
        }

        it("returns empty data for an empty/absent folder") {
            coEvery { caseFileRepository.findSubfoldersWithStatus(1, "ghost/", "ghost/%") } returns emptyList()
            coEvery { caseFileRepository.countImmediateFiles(1, "ghost/") } returns 0L

            val res = service.listFolder(case, "ghost", Pageable.from(0, 10))

            res.totalCount shouldBe 0L
            res.data shouldBe emptyList()
            res.hasNext shouldBe false
        }
    }

    describe("deleteFolder") {
        it("logs each file, queues an S3 deletion per file, deletes by key, bumps the case") {
            coEvery { accessControlService.canEditCase(any()) } returns true
            coEvery { caseFileRepository.findSubtreeFiles(1, "dir/%") } returns listOf(
                SubtreeFileProjection("dir/a.pdf", "UPLOADED"),
                SubtreeFileProjection("dir/sub/b.pdf", "PENDING"),
            )
            coEvery { history.logFileDeleted(any(), any(), any()) } returns Unit
            val scheduled = io.mockk.slot<List<String>>()
            coEvery { caseFileService.scheduleS3Deletion(case, capture(scheduled)) } returns Unit
            val deletedKeys = io.mockk.slot<Collection<String>>()
            coEvery { caseFileRepository.deleteAllByCaseIdAndKeyIn(eq(1), capture(deletedKeys)) } returns Unit
            coEvery { caseRepository.update(any()) } answers { firstArg() }

            service.deleteFolder(case, "dir")

            io.mockk.coVerify(exactly = 2) { history.logFileDeleted(any(), any(), any()) }
            scheduled.captured.sorted() shouldBe listOf("CASE-1/dir/a.pdf", "CASE-1/dir/sub/b.pdf")
            deletedKeys.captured.sorted() shouldBe listOf("dir/a.pdf", "dir/sub/b.pdf")
        }

        it("is a no-op when no file matches the folder") {
            coEvery { accessControlService.canEditCase(any()) } returns true
            coEvery { caseFileRepository.findSubtreeFiles(1, "ghost/%") } returns emptyList()

            service.deleteFolder(case, "ghost")

            io.mockk.coVerify(exactly = 0) { caseFileRepository.deleteAllByCaseIdAndKeyIn(any(), any()) }
            io.mockk.coVerify(exactly = 0) { caseFileService.scheduleS3Deletion(any(), any()) }
        }
    }

    describe("zipFolder") {
        it("gathers matched subtree keys and delegates to the background zip job") {
            val job = io.smileinspector.cms.dto.ZipFilesBackgroundJobStatusResponse(
                jobUid = "job-1", status = "IN_PROGRESS", zipPresignedUrl = null
            )
            coEvery { caseFileRepository.findSubtreeFiles(1, "dir/%") } returns listOf(
                SubtreeFileProjection("dir/a.pdf", "UPLOADED"),
                SubtreeFileProjection("dir/sub/b.pdf", "UPLOADED"),
            )
            val keysSlot = io.mockk.slot<Set<String>>()
            coEvery { caseFileService.zipFilesInBackground(any(), capture(keysSlot)) } returns job

            val res = service.zipFolder(case, "dir")

            res.jobUid shouldBe "job-1"
            keysSlot.captured shouldBe setOf("dir/a.pdf", "dir/sub/b.pdf")
        }
    }
})
