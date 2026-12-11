package io.smileinspector.cms.service

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.smileinspector.cms.entity.PendingS3Deletion
import io.smileinspector.cms.repository.PendingS3DeletionRepository
import java.util.UUID

class PendingS3DeletionWorkerTest : DescribeSpec({
    val repository = mockk<PendingS3DeletionRepository>()
    val storageService = mockk<StorageService>()
    val worker = PendingS3DeletionWorker(repository, storageService, mockk())

    val accountUid = UUID.randomUUID()

    beforeTest { io.mockk.clearAllMocks() }

    describe("processBatch") {
        it("claims a batch, deletes per region from S3, removes the rows, and returns true") {
            val rows = listOf(
                PendingS3Deletion(id = 1, s3Key = "CASE-1/a.pdf", accountUid = accountUid, region = "us-east-1"),
                PendingS3Deletion(id = 2, s3Key = "CASE-1/b.pdf", accountUid = accountUid, region = "us-east-1"),
            )
            coEvery { repository.lockBatchForProcessing(PendingS3DeletionWorker.BATCH_SIZE) } returns rows
            coEvery { storageService.deleteFiles("us-east-1", listOf("CASE-1/a.pdf", "CASE-1/b.pdf")) } returns Unit
            coEvery { repository.deleteByIdIn(listOf(1L, 2L)) } returns Unit

            worker.processBatch() shouldBe true

            coVerify { storageService.deleteFiles("us-east-1", listOf("CASE-1/a.pdf", "CASE-1/b.pdf")) }
            coVerify { repository.deleteByIdIn(listOf(1L, 2L)) }
        }

        it("groups deletions by region") {
            val rows = listOf(
                PendingS3Deletion(id = 1, s3Key = "a.pdf", accountUid = accountUid, region = "eu-central-1"),
                PendingS3Deletion(id = 2, s3Key = "b.pdf", accountUid = accountUid, region = "us-east-1"),
            )
            coEvery { repository.lockBatchForProcessing(PendingS3DeletionWorker.BATCH_SIZE) } returns rows
            coEvery { storageService.deleteFiles(any(), any()) } returns Unit
            coEvery { repository.deleteByIdIn(any()) } returns Unit

            worker.processBatch() shouldBe true

            coVerify { storageService.deleteFiles("eu-central-1", listOf("a.pdf")) }
            coVerify { storageService.deleteFiles("us-east-1", listOf("b.pdf")) }
        }

        it("skips rows without a region and does not delete them") {
            val rows = listOf(PendingS3Deletion(id = 1, s3Key = "legacy.pdf", accountUid = null))
            coEvery { repository.lockBatchForProcessing(PendingS3DeletionWorker.BATCH_SIZE) } returns rows

            worker.processBatch() shouldBe false

            coVerify(exactly = 0) { storageService.deleteFiles(any(), any()) }
            coVerify(exactly = 0) { repository.deleteByIdIn(any()) }
        }

        it("returns false when the outbox is empty") {
            coEvery { repository.lockBatchForProcessing(PendingS3DeletionWorker.BATCH_SIZE) } returns emptyList()

            worker.processBatch() shouldBe false

            coVerify(exactly = 0) { storageService.deleteFiles(any(), any()) }
            coVerify(exactly = 0) { repository.deleteByIdIn(any()) }
        }

        it("returns false and keeps rows for retry when the S3 delete fails") {
            val rows = listOf(PendingS3Deletion(id = 1, s3Key = "CASE-1/a.pdf", accountUid = accountUid, region = "us-east-1"))
            coEvery { repository.lockBatchForProcessing(PendingS3DeletionWorker.BATCH_SIZE) } returns rows
            coEvery { storageService.deleteFiles(any(), any()) } throws RuntimeException("S3 down")

            worker.processBatch() shouldBe false

            coVerify(exactly = 0) { repository.deleteByIdIn(any()) }
        }
    }
})
