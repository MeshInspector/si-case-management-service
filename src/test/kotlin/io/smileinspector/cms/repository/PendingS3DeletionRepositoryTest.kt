package io.smileinspector.cms.repository

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.entity.PendingS3Deletion

@MicronautTest(transactional = false, environments = [Environment.TEST])
class PendingS3DeletionRepositoryTest(
    private val repository: PendingS3DeletionRepository,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()
        init { postgres.start() }
    }

    init {
        register(postgres.instance.perProject())

        beforeTest { repository.deleteAll() }

        describe("PendingS3DeletionRepository") {
            it("saves rows and reads a bounded batch ordered by created_at") {
                repository.save(PendingS3Deletion(s3Key = "CASE-1/a.pdf"))
                repository.save(PendingS3Deletion(s3Key = "CASE-1/b.pdf"))
                repository.save(PendingS3Deletion(s3Key = "CASE-1/c.pdf"))

                val batch = repository.lockBatchForProcessing(2)
                batch.size shouldBe 2
                batch.map { it.s3Key } shouldBe listOf("CASE-1/a.pdf", "CASE-1/b.pdf")
            }

            it("deletes processed rows by id") {
                val a = repository.save(PendingS3Deletion(s3Key = "CASE-1/a.pdf"))
                repository.save(PendingS3Deletion(s3Key = "CASE-1/b.pdf"))

                repository.deleteByIdIn(listOf(a.id))

                repository.lockBatchForProcessing(10).map { it.s3Key } shouldBe listOf("CASE-1/b.pdf")
            }
        }
    }
}
