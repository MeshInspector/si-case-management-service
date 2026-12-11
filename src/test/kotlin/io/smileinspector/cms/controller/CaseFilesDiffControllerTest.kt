package io.smileinspector.cms.controller

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.micronaut.context.env.Environment
import io.micronaut.core.type.Argument
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.smileinspector.cms.config.CaseTableCleaner
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.CaseFilesDiffItemDto
import io.smileinspector.cms.dto.CaseFilesDiffRequestDto
import io.smileinspector.cms.dto.CaseFilesDiffResponseDto
import io.smileinspector.cms.dto.FilePathsRequestDto
import io.smileinspector.cms.dto.PresignedUrlResponseDto
import io.smileinspector.cms.dto.UploadCompleteFileDto
import io.smileinspector.cms.dto.UploadsCompleteExtendedDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseFileStatus
import io.smileinspector.cms.repository.CaseFileRepository
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.service.CaseService
import java.time.OffsetDateTime
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseFilesDiffControllerTest(
    @Client("/") private val client: HttpClient,
    private val caseRepository: CaseRepository,
    private val caseTableCleaner: CaseTableCleaner,
    private val caseService: CaseService,
    private val caseFileRepository: CaseFileRepository,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()
        init { postgres.start() }
    }

    init {
        register(postgres.instance.perProject())

        beforeTest {
            caseTableCleaner.deleteAllCasesIncludingDeleted()
        }

        describe("POST /v1/cases/{caseCode}/diff") {
            it("[200] returns diff for simple success path") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Diff",
                    patientFirstName = "John",
                    patientLastName = "Diff",
                    externalId = "REF-DIFF",
                    caseName = "Diff Case"
                )
                val createdCase: Case = caseService.create(caseDto)

                val presignedUrlRequestDto = FilePathsRequestDto(filePaths = setOf("server-only.txt", "both-equal.txt"))
                val presignedUrlResponseDto = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls",
                        presignedUrlRequestDto
                    ), Argument.listOf(PresignedUrlResponseDto::class.java))
                presignedUrlResponseDto.status shouldBe HttpStatus.CREATED
                val uids = presignedUrlResponseDto.body()!!.map { it.uid }

                val completeRequestDto = UploadsCompleteExtendedDto(
                    files = uids.map { UploadCompleteFileDto(it, 123, "cs") }
                )
                val completeResponseDto = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete-extended", completeRequestDto),
                    Void::class.java)
                completeResponseDto.status shouldBe HttpStatus.NO_CONTENT

                val allFiles = caseFileRepository.findAllByCaseId(createdCase.id)
                allFiles.size shouldBe 2
                allFiles.all { it.status == CaseFileStatus.UPLOADED } shouldBe true

                val lastSync = OffsetDateTime.now().minusDays(1)
                val clientFiles = listOf(
                    CaseFilesDiffItemDto(key = "client-only.txt", fileSize = 10, checksum = "c1", fileUpdatedAt = lastSync.plusHours(1)),
                    CaseFilesDiffItemDto(key = "both-equal.txt", fileSize = 123, checksum = "cs", fileUpdatedAt = lastSync.plusHours(1))
                )
                val diffReqDto = CaseFilesDiffRequestDto(clientFiles = clientFiles, lastSyncTime = lastSync)

                val diffReq = HttpRequest.POST("/v1/cases/${createdCase.code}/diff", diffReqDto)
                val diffResp = client.toBlocking().exchange(diffReq, CaseFilesDiffResponseDto::class.java)

                diffResp.status shouldBe HttpStatus.OK
                val body = diffResp.body()
                body shouldNotBe null
                body!!.upload.toSet() shouldBe setOf("client-only.txt")
                body.download.toSet() shouldBe setOf("server-only.txt")
                body.deleteLocal shouldBe emptyList()
                body.deleteRemote shouldBe emptyList()
            }

            it("[200] deletes locally only files deleted on the server after lastSyncTime") {
                val createdCase: Case = caseService.create(
                    CaseDto(
                        doctorFirstName = "Dr",
                        doctorLastName = "Deleted",
                        patientFirstName = "John",
                        patientLastName = "Deleted",
                        externalId = "REF-DIFF-DELETED",
                        caseName = "Deleted Diff Case"
                    )
                )
                val uids = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", FilePathsRequestDto(filePaths = setOf("deleted.txt"))),
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                ).body()!!.map { it.uid }
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete-extended", UploadsCompleteExtendedDto(files = uids.map { UploadCompleteFileDto(it, 123, "cs") })),
                    Void::class.java
                )
                val lastSync = OffsetDateTime.now()
                client.toBlocking().exchange(
                    HttpRequest.DELETE("/v1/cases/${createdCase.code}/files", FilePathsRequestDto(filePaths = setOf("deleted.txt"))),
                    Void::class.java
                )

                val clientFiles = listOf(
                    CaseFilesDiffItemDto(key = "deleted.txt", fileSize = 123, checksum = "cs", fileUpdatedAt = lastSync.minusMinutes(1)),
                    CaseFilesDiffItemDto(key = "never-on-server.txt", fileSize = 10, checksum = "c1", fileUpdatedAt = lastSync.minusMinutes(1))
                )
                val body = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/diff", CaseFilesDiffRequestDto(clientFiles = clientFiles, lastSyncTime = lastSync)),
                    CaseFilesDiffResponseDto::class.java
                ).body()!!

                body.deleteLocal shouldBe listOf("deleted.txt")
                body.upload shouldBe listOf("never-on-server.txt")
            }

            it("[423] returns LOCKED when case is locked by another user") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Locked",
                    patientFirstName = "John",
                    patientLastName = "Locked",
                    externalId = "REF-DIFF-LOCKED",
                    caseName = "Locked Diff Case"
                )
                val createdCase = caseService.create(caseDto)

                val dbCase = caseRepository.findOneByCode(createdCase.code).get()
                val differentUserUid = UUID.fromString("00000000-0000-0000-0000-000000000199")
                caseRepository.update(dbCase.copy(isLocked = true, lockedByUid = differentUserUid, lockedAt = OffsetDateTime.now()))

                val caseDiffRequestDto = CaseFilesDiffRequestDto(clientFiles = emptyList(), lastSyncTime = OffsetDateTime.now())

                val ex = shouldThrow<HttpClientResponseException> {
                    val req = HttpRequest.POST("/v1/cases/${createdCase.code}/diff", caseDiffRequestDto)
                    client.toBlocking().exchange(req, CaseFilesDiffResponseDto::class.java)
                }
                ex.status shouldBe HttpStatus.LOCKED
            }
        }
    }
}