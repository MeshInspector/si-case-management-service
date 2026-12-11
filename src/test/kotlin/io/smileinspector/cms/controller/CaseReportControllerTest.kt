package io.smileinspector.cms.controller

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.security.authentication.Authentication
import io.micronaut.security.utils.SecurityService
import io.micronaut.test.annotation.MockBean
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkClass
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.CaseReportAlignerSteps
import io.smileinspector.cms.dto.CaseReportAligners
import io.smileinspector.cms.dto.CaseReportAttachment
import io.smileinspector.cms.dto.CaseReportAttachmentType
import io.smileinspector.cms.dto.CaseReportIpr
import io.smileinspector.cms.dto.CaseReportIprStage
import io.smileinspector.cms.dto.CaseReportPerson
import io.smileinspector.cms.dto.CaseReportResponse
import io.smileinspector.cms.dto.CaseReportStageRange
import io.smileinspector.cms.dto.CaseReportTooth
import io.smileinspector.cms.dto.CaseReportToothStatus
import io.smileinspector.cms.dto.UploadUrlDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseFile
import io.smileinspector.cms.entity.CaseFileStatus
import io.smileinspector.cms.repository.CaseFileRepository
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.service.CaseService
import io.smileinspector.cms.service.RESTRICTED_CASE_CODE_ATTR
import io.smileinspector.cms.service.RESTRICTED_FILE_PATHS_ATTR
import io.smileinspector.cms.service.StorageService
import java.util.Optional
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseReportControllerTest(
    @Client("/") private val client: HttpClient,
    private val caseService: CaseService,
    private val caseRepository: CaseRepository,
    private val securityService: SecurityService,
    private val storageService: StorageService,
    private val caseFileRepository: CaseFileRepository,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()
        private val TEST_USER_UID = UUID.fromString("00000000-0000-0000-0000-000000000001")
        private val TEST_ACCOUNT_UID = UUID.fromString("00000000-0000-0000-0000-000000000002")

        init {
            postgres.start()
        }
    }

    init {
        register(postgres.instance.perProject())

        describe("GET /v1/cases/{caseCode}/reports/json") {
            it("[200] returns the report of every revision with photos and previews") {
                mockAuth()
                val case = createCase()
                storeSummary(
                    case, """
                    {
                      "Header": { "Patient First Name": "Stale", "Doctor First Name": "Stale" },
                      "DoctorsComments": "stale notes",
                      "Setups": [
                        {
                          "Name": "Setup 1", "Uid": "uid-1", "Main": true, "Parent": "", "ParentUid": "", "Status": "Approved",
                          "CreatedAt": "2026-11-01T10:00:00Z",
                          "Maxillary aligners number": 20, "Mandibular aligners number": 22,
                          "IPRSection": { "ContactIPR": [
                            { "toothFDI": 11, "nextToothFDI": 21, "iprAtStages": [ { "5": 0.20000000298023224 }, { "8": 0.10000000149011612 } ] },
                            { "toothFDI": 31, "nextToothFDI": 41, "iprAtStages": null }
                          ] },
                          "AttachmentsSection": [
                            { "FDI": 11, "status": "Normal", "Attachments": [
                              { "Library Name": "Lib", "Shape Name": "Box", "Stage Start": 1, "Stage End": 20,
                                "Volume Modification Type": "Additive", "Connection type": "Glued" }
                            ] },
                            { "FDI": 12, "status": "Locked" }
                          ],
                          "AlignersSpecificationSection": [
                            { "FDI": 11, "status": "Normal", "Start Moving Stage": 1, "Stop Moving Stage": 14 },
                            { "FDI": 12, "status": "Locked" },
                            { "FDI": 13, "status": "Normal", "Start Moving Stage": "None", "Stop Moving Stage": "None" },
                            { "FDI": 18, "status": "NotExist" },
                            { "FDI": 28, "status": "Extracted", "extractedOnStage": 3 },
                            { "FDI": 38, "status": "Strange" }
                          ]
                        },
                        { "Name": "Setup 2", "Uid": "uid-2", "Main": false, "Parent": "Setup 1", "ParentUid": "uid-1", "Status": "None" }
                      ]
                    }
                    """
                )
                storeFiles(
                    case,
                    "photos/b.JPG", "a.png", "notes.pdf",
                    "segmentation/job/pair.png", "articulation/job/pair.png", "cbct-segmentation/job/slice.png",
                    "Preview/Facial_${case.code}_Setup_1_Final.png",
                    "Preview/Left_${case.code}_uid-2_Initial.png",
                    "Preview/Facial_${case.code}_Deleted_setup_Final.png",
                    "Preview/Facial_OTHER_Setup_1_Final.png",
                )
                caseFileRepository.save(CaseFile.from(case, "pending.png"))

                val report = findReport(case.code)

                report.caseCode shouldBe case.code
                report.patient shouldBe CaseReportPerson("Pat", "Owner")
                report.doctor shouldBe CaseReportPerson("Doc", "Smith")
                report.doctorNotes shouldBe "Close the gap"
                report.photos.map { it.filePath } shouldBe listOf("a.png", "photos/b.JPG")
                report.photos.first().url shouldBe "https://files.test/${case.code}/a.png"
                report.photos.first().expiresIn shouldBe 900

                val (first, second) = report.revisions
                first.revisionUid shouldBe "uid-1"
                first.revisionName shouldBe "Setup 1"
                first.revisionParentName shouldBe null
                first.revisionParentUid shouldBe null
                first.status shouldBe "Approved"
                first.isMain shouldBe true
                first.createdAt shouldBe "2026-11-01T10:00:00Z"
                first.aligners shouldBe CaseReportAligners(CaseReportAlignerSteps(20, 2), CaseReportAlignerSteps(22, 0))
                first.teeth shouldBe listOf(
                    CaseReportTooth(
                        11, CaseReportToothStatus.NORMAL, null, CaseReportStageRange(1, 14),
                        listOf(CaseReportAttachment(CaseReportAttachmentType.ADDITIVE, 1, 20, "Lib", "Box", "Glued")),
                    ),
                    CaseReportTooth(12, CaseReportToothStatus.LOCKED, null, null),
                    CaseReportTooth(13, CaseReportToothStatus.NORMAL, null, null),
                    CaseReportTooth(18, CaseReportToothStatus.MISSING, null, null),
                    CaseReportTooth(28, CaseReportToothStatus.EXTRACTED, 3, null),
                    CaseReportTooth(38, CaseReportToothStatus.UNKNOWN, null, null),
                )
                first.ipr shouldBe listOf(
                    CaseReportIpr(11, 21, 0.3, listOf(CaseReportIprStage(5, 0.2), CaseReportIprStage(8, 0.1)))
                )
                first.previews.map { Triple(it.projection, it.stage, it.filePath) } shouldBe listOf(
                    Triple("Facial", "Final", "Preview/Facial_${case.code}_Setup_1_Final.png")
                )

                second.revisionParentName shouldBe "Setup 1"
                second.revisionParentUid shouldBe "uid-1"
                second.createdAt shouldBe null
                second.aligners shouldBe CaseReportAligners(CaseReportAlignerSteps(0, 0), CaseReportAlignerSteps(0, 0))
                second.teeth shouldBe emptyList()
                second.ipr shouldBe emptyList()
                second.previews.map { Triple(it.projection, it.stage, it.filePath) } shouldBe listOf(
                    Triple("Left", "Initial", "Preview/Left_${case.code}_uid-2_Initial.png")
                )
            }

            it("[200] returns one revision by uid") {
                mockAuth()
                val case = createCase()
                storeSummary(
                    case, """
                    { "Setups": [
                      { "Name": "Setup 1", "Uid": "uid-1", "Main": true, "Status": "None" },
                      { "Name": "Setup 2", "Uid": "uid-2", "Main": false, "Status": "None" }
                    ] }
                    """
                )

                val report = findReport(case.code, "?revisionUid=uid-2")

                report.revisions.map { it.revisionUid } shouldBe listOf("uid-2")
            }

            it("[200] returns no revisions for a case without the summary file") {
                mockAuth()
                val case = createCase()
                storeFiles(case, "a.png")

                val report = findReport(case.code)

                report.revisions shouldBe emptyList()
                report.photos.map { it.filePath } shouldBe listOf("a.png")
            }

            it("[404] fails for an unknown revision") {
                mockAuth()
                val case = createCase()
                storeSummary(case, """{ "Setups": [ { "Name": "Setup 1", "Uid": "uid-1", "Main": true, "Status": "None" } ] }""")

                statusOf("/v1/cases/${case.code}/reports/json?revisionUid=nope") shouldBe HttpStatus.NOT_FOUND
            }

            it("[404] fails when case not found") {
                mockAuth()

                statusOf("/v1/cases/NOPE/reports/json") shouldBe HttpStatus.NOT_FOUND
            }

            it("[403] rejects a token restricted to files") {
                val case = createCase()
                mockAuth(mapOf(RESTRICTED_CASE_CODE_ATTR to case.code, RESTRICTED_FILE_PATHS_ATTR to listOf("a.png")))

                statusOf("/v1/cases/${case.code}/reports/json") shouldBe HttpStatus.FORBIDDEN
            }
        }
    }

    private suspend fun createCase(): Case {
        mockAuth()
        coEvery { storageService.makeDownloadUrl(any(), any(), any()) } answers {
            UploadUrlDto(secondArg(), "https://files.test/${secondArg<String>()}", 900)
        }
        val created = caseService.create(
            CaseDto(
                doctorFirstName = "Doc",
                doctorLastName = "Smith",
                patientFirstName = "Pat",
                patientLastName = "Owner",
                caseName = "Report Case",
                description = "Close the gap",
            )
        )
        return caseRepository.findOneByCode(created.code).get()
    }

    private suspend fun storeSummary(case: Case, content: String) {
        val key = "case_summary_info_${case.code}.json"
        storeFiles(case, key)
        coEvery {
            storageService.readFileOrNull(match { it.id == case.id }, CaseFile.getRemotePath(case, key))
        } returns content.trimIndent().toByteArray()
    }

    private suspend fun storeFiles(case: Case, vararg keys: String) {
        keys.forEach { caseFileRepository.save(CaseFile.from(case, it).copy(status = CaseFileStatus.UPLOADED)) }
    }

    private fun findReport(caseCode: String, query: String = ""): CaseReportResponse =
        client.toBlocking().retrieve(
            HttpRequest.GET<Any>("/v1/cases/$caseCode/reports/json$query"),
            CaseReportResponse::class.java
        )

    private fun statusOf(uri: String): HttpStatus =
        shouldThrow<HttpClientResponseException> {
            client.toBlocking().exchange(HttpRequest.GET<Any>(uri), Any::class.java)
        }.status

    @MockBean(StorageService::class)
    fun storageService(): StorageService = mockk()

    private fun mockAuth(restrictions: Map<String, Any> = emptyMap()) {
        val mockAuth = mockkClass(Authentication::class)
        every { mockAuth.name } returns "test-user"
        every { mockAuth.roles } returns listOf(Permission.CASES_READ, Permission.VIEW_ALL_ACCOUNT_CASES)
        every { mockAuth.attributes } returns mapOf(
            "userUid" to TEST_USER_UID,
            "accountUid" to TEST_ACCOUNT_UID,
        ) + restrictions
        every { securityService.authentication } returns Optional.of(mockAuth)
    }
}
