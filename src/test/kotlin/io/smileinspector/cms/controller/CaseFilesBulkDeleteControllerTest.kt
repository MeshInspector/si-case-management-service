package io.smileinspector.cms.controller

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment
import io.micronaut.core.type.Argument
import io.micronaut.data.model.Pageable
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.smileinspector.cms.config.CaseTableCleaner
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.FilePathsRequestDto
import io.smileinspector.cms.dto.PresignedUrlResponseDto
import io.smileinspector.cms.entity.CaseEventType
import io.smileinspector.cms.repository.CaseFileRepository
import io.smileinspector.cms.repository.CaseHistoryRepository
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.service.CaseService
import java.time.OffsetDateTime
import java.util.Optional
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseFilesBulkDeleteControllerTest(
    @Client("/") private val client: HttpClient,
    private val caseRepository: CaseRepository,
    private val caseTableCleaner: CaseTableCleaner,
    private val caseService: CaseService,
    private val caseFileRepository: CaseFileRepository,
    private val caseHistoryRepository: CaseHistoryRepository,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()
    }

    init {
        register(postgres.instance.perProject())

        beforeTest {
            caseTableCleaner.deleteAllCasesIncludingDeleted()
        }

        describe("DELETE /v1/cases/{caseCode}/files") {
            it("should delete files by paths and return 204") {
                val caseDto = CaseDto(
                    doctorFirstName = "Sandra",
                    doctorLastName = "Bulklock",
                    patientFirstName = "Delete",
                    patientLastName = "Bulk",
                    externalId = "2323223",
                    caseName = "Bulk Delete Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(setOf("a.pdf", "b.pdf"))
                val startReq = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResp = client.toBlocking().exchange(startReq, Argument.listOf(PresignedUrlResponseDto::class.java))
                startResp.status shouldBe HttpStatus.CREATED

                val deleteDto = FilePathsRequestDto(setOf("a.pdf", "b.pdf"))
                val deleteReq: HttpRequest<FilePathsRequestDto> = HttpRequest.DELETE("/v1/cases/${createdCase.code}/files", deleteDto)
                val deleteResp = client.toBlocking().exchange(deleteReq, Optional::class.java)
                deleteResp.status shouldBe HttpStatus.NO_CONTENT

                val dbFiles = caseFileRepository.findAllByCaseId(createdCase.id, Pageable.UNPAGED)
                dbFiles.content.size shouldBe 0

                val historyPage = caseHistoryRepository.findAllByCaseCode(createdCase.code, Pageable.unpaged())
                val allEvents = historyPage.toList()
                allEvents.count { it.eventType == CaseEventType.FILE_DELETED } shouldBe 2
            }

            it("[404] should return 404 when case not found") {
                val deleteDto = FilePathsRequestDto(setOf("x.pdf"))
                val ex = shouldThrow<HttpClientResponseException> {
                    val req: HttpRequest<FilePathsRequestDto> = HttpRequest.DELETE("/v1/cases/NOCASE/files", deleteDto)
                    client.toBlocking().exchange(req, String::class.java)
                }
                ex.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[423] should fail when case is locked by another user") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Delete",
                    patientFirstName = "Mr",
                    patientLastName = "Bulk",
                    externalId = "323243",
                    caseName = "Bulk Delete Lock"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(setOf("c.pdf"))
                val startReq = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                client.toBlocking().exchange(startReq, Argument.listOf(PresignedUrlResponseDto::class.java))

                val dbCase = caseRepository.findOneByCode(createdCase.code).get()
                val lockedCase = dbCase.copy(
                    isLocked = true,
                    lockedByUid = UUID.fromString("00000000-0000-0000-0000-000000000099"),
                    lockedAt = OffsetDateTime.now()
                )
                caseRepository.update(lockedCase)

                val deleteDto = FilePathsRequestDto(setOf("c.pdf"))
                val ex = shouldThrow<HttpClientResponseException> {
                    val req: HttpRequest<FilePathsRequestDto> = HttpRequest.DELETE("/v1/cases/${createdCase.code}/files", deleteDto)
                    client.toBlocking().exchange(req, String::class.java)
                }
                ex.status shouldBe HttpStatus.LOCKED
            }
        }
    }
}
