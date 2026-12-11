package io.smileinspector.cms.controller

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.smileinspector.cms.config.CaseTableCleaner
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.FolderContentsResponse
import io.smileinspector.cms.dto.FolderItemType
import io.smileinspector.cms.dto.FolderPathRequestDto
import io.smileinspector.cms.dto.ZipFilesBackgroundJobStatusResponse
import io.smileinspector.cms.entity.CaseFile
import io.smileinspector.cms.repository.CaseFileRepository
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.repository.PendingS3DeletionRepository
import io.smileinspector.cms.service.CaseService

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseFoldersControllerTest(
    @Client("/") private val client: HttpClient,
    val caseRepository: CaseRepository,
    private val caseTableCleaner: CaseTableCleaner,
    val caseService: CaseService,
    val caseFileRepository: CaseFileRepository,
    val pendingS3DeletionRepository: PendingS3DeletionRepository,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()
        init { postgres.start() }
    }

    init {
        register(postgres.instance.perProject())

        beforeTest {
            pendingS3DeletionRepository.deleteAll()
            caseTableCleaner.deleteAllCasesIncludingDeleted()
        }

        suspend fun seedCaseWithFiles(): String {
            val created = caseService.create(
                CaseDto(
                    doctorFirstName = "Dr", doctorLastName = "Smith",
                    patientFirstName = "John", patientLastName = "Doe",
                    externalId = "REF1", caseName = "Folders Case",
                )
            )
            val case = caseRepository.findOneByCode(created.code).get()
            listOf("root.txt", "contracts/a.pdf", "contracts/legal/c.pdf", "photos/p.jpg")
                .forEach { caseFileRepository.save(CaseFile.from(case, it)) }
            return created.code
        }

        describe("GET /v1/cases/{caseCode}/folders") {
            it("lists root subfolders then files in a single paginated stream") {
                val code = seedCaseWithFiles()

                val res = client.toBlocking().retrieve(
                    HttpRequest.GET<Any>("/v1/cases/$code/folders?page=0&size=10"),
                    FolderContentsResponse::class.java
                )

                res.totalCount shouldBe 3L // contracts, photos, root.txt
                res.data.map { it.type } shouldBe listOf(
                    FolderItemType.FOLDER, FolderItemType.FOLDER, FolderItemType.FILE
                )
                res.data[0].name shouldBe "contracts"
                res.data[2].path shouldBe "root.txt"
            }

            it("lists a nested folder's contents") {
                val code = seedCaseWithFiles()

                val res = client.toBlocking().retrieve(
                    HttpRequest.GET<Any>("/v1/cases/$code/folders?path=contracts&page=0&size=10"),
                    FolderContentsResponse::class.java
                )

                res.path shouldBe "contracts/"
                res.data.map { it.name } shouldBe listOf("legal", "a.pdf")
            }
        }

        describe("DELETE /v1/cases/{caseCode}/folders") {
            it("removes the subtree and queues S3 deletions to the outbox") {
                val code = seedCaseWithFiles()
                val case = caseRepository.findOneByCode(code).get()

                val resp = client.toBlocking().exchange(
                    HttpRequest.DELETE("/v1/cases/$code/folders", FolderPathRequestDto(path = "contracts")),
                    Void::class.java
                )
                resp.status shouldBe HttpStatus.NO_CONTENT

                caseFileRepository.findAllByCaseId(case.id).map { it.key }.sorted() shouldBe
                    listOf("photos/p.jpg", "root.txt")
                pendingS3DeletionRepository.lockBatchForProcessing(10).map { it.s3Key }.sorted() shouldBe
                    listOf("$code/contracts/a.pdf", "$code/contracts/legal/c.pdf")
            }

            it("does not treat '_' in a folder name as a LIKE wildcard — sibling files survive") {
                val created = caseService.create(
                    CaseDto(
                        doctorFirstName = "Dr", doctorLastName = "Wild",
                        patientFirstName = "Jane", patientLastName = "Roe",
                        externalId = "REF2", caseName = "Wildcard Case",
                    )
                )
                val code = created.code
                val case = caseRepository.findOneByCode(code).get()
                caseFileRepository.save(CaseFile.from(case, "a_b/x.pdf")) // target folder "a_b/"
                caseFileRepository.save(CaseFile.from(case, "axb/y.pdf")) // sibling: '_' must NOT match 'x'

                val resp = client.toBlocking().exchange(
                    HttpRequest.DELETE("/v1/cases/$code/folders", FolderPathRequestDto(path = "a_b")),
                    Void::class.java
                )
                resp.status shouldBe HttpStatus.NO_CONTENT

                // Only "a_b/x.pdf" must be deleted; "axb/y.pdf" must survive.
                caseFileRepository.findAllByCaseId(case.id).map { it.key } shouldBe listOf("axb/y.pdf")
            }
        }

        describe("root folder operations") {
            it("DELETE with an empty path removes every file in the case (root)") {
                val code = seedCaseWithFiles()
                val case = caseRepository.findOneByCode(code).get()

                val resp = client.toBlocking().exchange(
                    HttpRequest.DELETE("/v1/cases/$code/folders", FolderPathRequestDto(path = "")),
                    Void::class.java
                )
                resp.status shouldBe HttpStatus.NO_CONTENT

                caseFileRepository.findAllByCaseId(case.id) shouldBe emptyList()
                pendingS3DeletionRepository.lockBatchForProcessing(10).map { it.s3Key }.sorted() shouldBe
                    listOf("contracts/a.pdf", "contracts/legal/c.pdf", "photos/p.jpg", "root.txt").map { "$code/$it" }.sorted()
            }

            it("download-zip with an empty path zips the whole case (root)") {
                val code = seedCaseWithFiles()

                val res = client.toBlocking().retrieve(
                    HttpRequest.POST("/v1/cases/$code/folders/download-zip", FolderPathRequestDto(path = "")),
                    ZipFilesBackgroundJobStatusResponse::class.java
                )

                res.jobUid.isNotBlank() shouldBe true
            }
        }
    }
}
