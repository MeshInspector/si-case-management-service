package io.smileinspector.cms.controller

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.micronaut.context.env.Environment
import io.micronaut.core.type.Argument
import io.micronaut.data.model.Pageable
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
import io.smileinspector.cms.dto.CaseApplicationLinksDto
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.CasePatientShareRequestDto
import io.smileinspector.cms.dto.CaseRevisionDto
import io.smileinspector.cms.dto.CaseRevisionListResponse
import io.smileinspector.cms.dto.CaseRevisionRejectRequestDto
import io.smileinspector.cms.dto.MAX_REVISION_REJECT_COMMENT_LENGTH
import io.smileinspector.cms.dto.CaseRevisionRequestDto
import io.smileinspector.cms.dto.PatientSharedLinkListResponse
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseEventType
import io.smileinspector.cms.entity.CaseFile
import io.smileinspector.cms.entity.CaseFileStatus
import io.smileinspector.cms.repository.CaseFileRepository
import io.smileinspector.cms.repository.CaseHistoryRepository
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.service.CaseService
import io.smileinspector.cms.service.StorageService
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Optional
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseRevisionControllerTest(
    @Client("/") private val client: HttpClient,
    private val caseService: CaseService,
    private val caseRepository: CaseRepository,
    private val caseHistoryRepository: CaseHistoryRepository,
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

        describe("GET /v1/cases/{caseCode}/revisions") {
            it("[200] lists the revisions from the case summary file, skipping those without uid") {
                mockAuth(Permission.CASES_READ)

                val case = createCase("Summary Case")
                storeFile(
                    case, "case_summary_info_${case.code}.json", OffsetDateTime.now(), """
                    {
                      "Header": { "Order": "Summary Case", "Setups count": 3 },
                      "Setups": [
                        { "Maxillary aligners number": 10, "Name": "Setup 1", "Uid": "uid-1", "Main": false, "Parent": "", "Status": "Approved" },
                        { "Name": "Setup 2", "Uid": "uid-2", "Main": true, "Parent": "Setup 1", "Status": "None", "AttachmentsSection": [] },
                        { "Name": "Legacy", "Uid": null, "Main": false, "Parent": "", "Status": "None" }
                      ],
                      "DoctorsComments": ""
                    }
                    """
                )

                findRevisions(case.code) shouldBe listOf(
                    CaseRevisionDto("uid-1", "Setup 1", null, "Approved", isMain = false),
                    CaseRevisionDto("uid-2", "Setup 2", "Setup 1", "None", isMain = true),
                )
            }

            it("[200] applies statuses and main from the latest newer revisions summary, ignoring unknown revisions") {
                mockAuth(Permission.CASES_READ)

                val case = createCase("Overlay Case")
                val savedAt = OffsetDateTime.now().minusHours(3)
                storeFile(
                    case, "case_summary_info_${case.code}.json", savedAt, """
                    {
                      "Setups": [
                        { "Name": "Setup 1", "Uid": "uid-1", "Main": true, "Parent": "", "Status": "None" },
                        { "Name": "Setup 2", "Uid": "uid-2", "Main": false, "Parent": "Setup 1", "Status": "None" }
                      ]
                    }
                    """
                )
                storeFile(
                    case, "revisions/case_si_${case.code}_revisions_summary_2026_10_18_09_00_00_", savedAt.plusHours(1), """
                    { "Setups": [ { "Main": true, "Name": "Setup 1", "Status": "Rejected", "Uid": "uid-1" } ] }
                    """
                )
                storeFile(
                    case, "revisions/case_si_${case.code}_revisions_summary_2026_10_18_10_00_00_", savedAt.plusHours(2), """
                    {
                      "Setups": [
                        { "Main": false, "Name": "Setup 1", "Status": "Rejected", "Uid": "uid-1" },
                        { "Main": true, "Name": "Setup 2", "Status": "Approved", "Uid": "uid-2" },
                        { "Main": false, "Name": "Setup 3", "Status": "None", "Uid": "uid-3" }
                      ]
                    }
                    """
                )
                storeFile(
                    case, "revisions/case_si_${case.code}_revisions_summary_2026_10_18_11_00_00_", savedAt.plusHours(3),
                    """{ "Setups": [ { "Main": true, "Name": "Setup 1", "Status": "Approved", "Uid": "uid-1" } ] }""",
                    status = CaseFileStatus.PENDING,
                )

                findRevisions(case.code) shouldBe listOf(
                    CaseRevisionDto("uid-1", "Setup 1", null, "Rejected", isMain = false),
                    CaseRevisionDto("uid-2", "Setup 2", "Setup 1", "Approved", isMain = true),
                )
            }

            it("[200] keeps main from the case summary file when the revisions summary marks an unknown revision as main") {
                mockAuth(Permission.CASES_READ)

                val case = createCase("Unknown Main Case")
                val savedAt = OffsetDateTime.now().minusHours(1)
                storeFile(
                    case, "case_summary_info_${case.code}.json", savedAt,
                    """{ "Setups": [ { "Name": "Setup 1", "Uid": "uid-1", "Main": true, "Parent": "", "Status": "None" } ] }"""
                )
                storeFile(
                    case, "revisions/case_si_${case.code}_revisions_summary_2026_10_18_09_00_00_", savedAt.plusMinutes(30), """
                    {
                      "Setups": [
                        { "Main": false, "Name": "Setup 1", "Status": "Rejected", "Uid": "uid-1" },
                        { "Main": true, "Name": "Setup 2", "Status": "Approved", "Uid": "uid-2" }
                      ]
                    }
                    """
                )

                findRevisions(case.code) shouldBe listOf(
                    CaseRevisionDto("uid-1", "Setup 1", null, "Rejected", isMain = true),
                )
            }

            it("[200] ignores a revisions summary older than the case summary file") {
                mockAuth(Permission.CASES_READ)

                val case = createCase("Stale Overlay Case")
                val savedAt = OffsetDateTime.now()
                storeFile(
                    case, "revisions/case_si_${case.code}_revisions_summary_2026_10_18_09_00_00.json", savedAt.minusHours(1),
                    """{ "Setups": [ { "Main": true, "Name": "Setup 1", "Status": "Rejected", "Uid": "uid-1" } ] }"""
                )
                storeFile(
                    case, "case_summary_info_${case.code}.json", savedAt,
                    """{ "Setups": [ { "Name": "Setup 1", "Uid": "uid-1", "Main": true, "Parent": "", "Status": "Approved" } ] }"""
                )

                findRevisions(case.code) shouldBe listOf(
                    CaseRevisionDto("uid-1", "Setup 1", null, "Approved", isMain = true),
                )
            }

            it("[200] returns no revisions when the case has no summary files") {
                mockAuth(Permission.CASES_READ)

                val case = createCase("Bare Case")

                findRevisions(case.code) shouldBe emptyList()
            }

            it("[404] fails when case not found") {
                mockAuth(Permission.CASES_READ)

                shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(HttpRequest.GET<Any>("/v1/cases/NOPE/revisions"), Any::class.java)
                }.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[403] denies access to case from another account") {
                mockAuth(Permission.CASES_READ)

                val foreignCase = caseRepository.save(
                    Case(
                        code = "foreign-case-lst",
                        doctorFirstName = "Dr",
                        doctorLastName = "Foreign",
                        patientFirstName = "Jane",
                        patientLastName = "Roe",
                        accountUid = UUID.fromString("10000000-0000-0000-0000-000000000000"),
                        caseName = "Foreign Case"
                    )
                )

                shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/cases/${foreignCase.code}/revisions"),
                        Any::class.java
                    )
                }.status shouldBe HttpStatus.FORBIDDEN
            }
        }

        describe("POST /v1/cases/{caseCode}/revisions/reject") {
            it("[204] rejects revision and logs history") {
                mockAuth(Permission.CASES_WRITE, Permission.CASES_READ)

                val createdCase = caseService.create(
                    CaseDto(
                        patientFirstName = "John",
                        patientLastName = "Doe",
                        caseName = "Revision Case"
                    )
                )
                val revisionUid = UUID.randomUUID()
                val body = CaseRevisionRejectRequestDto(
                    revisionUid = revisionUid.toString(),
                    revisionName = "Revision A",
                    comment = "Wrong attachments"
                )

                val request = HttpRequest.POST("/v1/cases/${createdCase.code}/revisions/reject", body)
                val response = client.toBlocking().exchange(request, Any::class.java)

                response.status() shouldBe HttpStatus.NO_CONTENT

                val historyPage = caseHistoryRepository.findAllByCaseCode(createdCase.code, Pageable.unpaged())
                val revisionEvent = historyPage.toList().find { it.eventType == CaseEventType.REVISION_REJECTED }
                    ?: error("Expected REVISION_REJECTED event not found")

                revisionEvent.actorUid shouldBe TEST_USER_UID
                revisionEvent.payload["revisionUid"] shouldBe revisionUid.toString()
                revisionEvent.payload["revisionName"] shouldBe "Revision A"
                revisionEvent.payload["comment"] shouldBe "Wrong attachments"
            }

            it("[200] describes the rejection with its comment in the case history") {
                mockAuth(Permission.CASES_WRITE, Permission.CASES_READ)

                val createdCase = caseService.create(
                    CaseDto(patientFirstName = "Ann", patientLastName = "Roe", caseName = "Rejection History Case")
                )
                client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/cases/${createdCase.code}/revisions/reject",
                        CaseRevisionRejectRequestDto(revisionUid = "rev-1", revisionName = "Revision C", comment = "Move tooth 11")
                    ),
                    Any::class.java
                )

                val history = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/history"),
                    Argument.mapOf(String::class.java, Any::class.java)
                ).body()!!
                val rejectEvent = (history["items"] as List<*>)
                    .mapNotNull { it as? Map<*, *> }
                    .first { it["eventType"] == CaseEventType.REVISION_REJECTED.name }

                rejectEvent["actionDescription"] shouldBe
                    "Setup Revision C (rev-1) was rejected by Test User. Comment: \"Move tooth 11\""
            }

            it("[204] rejects revision without a comment") {
                mockAuth(Permission.CASES_WRITE, Permission.CASES_READ)

                val createdCase = caseService.create(
                    CaseDto(patientFirstName = "No", patientLastName = "Comment", caseName = "Rejection Without Comment")
                )

                client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/cases/${createdCase.code}/revisions/reject",
                        mapOf("revisionUid" to "rev-1", "revisionName" to "Revision D")
                    ),
                    Any::class.java
                ).status() shouldBe HttpStatus.NO_CONTENT

                val revisionEvent = caseHistoryRepository.findAllByCaseCode(createdCase.code, Pageable.unpaged())
                    .toList().single { it.eventType == CaseEventType.REVISION_REJECTED }
                revisionEvent.payload["comment"] shouldBe null
            }

            it("[400] fails when the comment is too long") {
                mockAuth(Permission.CASES_WRITE, Permission.CASES_READ)

                val createdCase = caseService.create(
                    CaseDto(patientFirstName = "Long", patientLastName = "Comment", caseName = "Rejection Long Comment")
                )

                shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/cases/${createdCase.code}/revisions/reject",
                            CaseRevisionRejectRequestDto(
                                revisionUid = "rev-1",
                                revisionName = "Revision E",
                                comment = "x".repeat(MAX_REVISION_REJECT_COMMENT_LENGTH + 1)
                            )
                        ),
                        Any::class.java
                    )
                }.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[204] allows reject when case locked by another user") {
                mockAuth(Permission.CASES_WRITE, Permission.CASES_READ)

                val createdCase = caseService.create(
                    CaseDto(
                        patientFirstName = "Locked",
                        patientLastName = "Case",
                        caseName = "Revision Case Locked"
                    )
                )
                val lockedCase = caseRepository.findOneByCode(createdCase.code).get().copy(
                    isLocked = true,
                    lockedByUid = UUID.fromString("00000000-0000-0000-0000-000000000099"),
                    lockedAt = OffsetDateTime.now()
                )
                caseRepository.update(lockedCase)

                val body = CaseRevisionRejectRequestDto(
                    revisionUid = UUID.randomUUID().toString(),
                    revisionName = "Revision Locked"
                )
                val request = HttpRequest.POST("/v1/cases/${createdCase.code}/revisions/reject", body)
                val response = client.toBlocking().exchange(request, Any::class.java)

                response.status() shouldBe HttpStatus.NO_CONTENT
            }

            it("[404] fails when case not found") {
                mockAuth(Permission.CASES_WRITE, Permission.CASES_READ)

                val body = CaseRevisionRejectRequestDto(
                    revisionUid = UUID.randomUUID().toString(),
                    revisionName = "Missing Case"
                )

                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases/NOPE/revisions/reject", body)
                    client.toBlocking().exchange(request, Any::class.java)
                }.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[403] denies access to case from another account") {
                mockAuth(Permission.CASES_WRITE, Permission.CASES_READ)

                val foreignCase = Case(
                    code = "foreign-case-rev",
                    doctorFirstName = "Dr",
                    doctorLastName = "Foreign",
                    patientFirstName = "Jane",
                    patientLastName = "Roe",
                    accountUid = UUID.fromString("10000000-0000-0000-0000-000000000000"),
                    caseName = "Foreign Case"
                )
                caseRepository.save(foreignCase)

                val body = CaseRevisionRejectRequestDto(
                    revisionUid = UUID.randomUUID().toString(),
                    revisionName = "Foreign Revision"
                )

                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases/${foreignCase.code}/revisions/reject", body)
                    client.toBlocking().exchange(request, Any::class.java)
                }.status shouldBe HttpStatus.FORBIDDEN
            }
        }

        describe("POST /v1/cases/{caseCode}/revisions/approve") {
            it("[204] approves revision and logs history") {
                mockAuth(Permission.CASES_WRITE, Permission.CASES_READ)

                val createdCase = caseService.create(
                    CaseDto(
                        patientFirstName = "John",
                        patientLastName = "Doe",
                        caseName = "Approved Revision Case"
                    )
                )
                val revisionUid = UUID.randomUUID().toString()
                val body = CaseRevisionRequestDto(revisionUid = revisionUid, revisionName = "Revision B")

                val response = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/revisions/approve", body),
                    Any::class.java
                )

                response.status() shouldBe HttpStatus.NO_CONTENT

                val historyPage = caseHistoryRepository.findAllByCaseCode(createdCase.code, Pageable.unpaged())
                val revisionEvent = historyPage.toList().find { it.eventType == CaseEventType.REVISION_APPROVED }
                    ?: error("Expected REVISION_APPROVED event not found")

                revisionEvent.actorUid shouldBe TEST_USER_UID
                revisionEvent.payload["revisionUid"] shouldBe revisionUid
                revisionEvent.payload["revisionName"] shouldBe "Revision B"
            }

            it("[200] describes the approval in the case history") {
                mockAuth(Permission.CASES_WRITE, Permission.CASES_READ)

                val createdCase = caseService.create(
                    CaseDto(patientFirstName = "Ann", patientLastName = "Roe", caseName = "Approval History Case")
                )
                client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/cases/${createdCase.code}/revisions/approve",
                        CaseRevisionRequestDto(revisionUid = "rev-1", revisionName = "Revision C")
                    ),
                    Any::class.java
                )

                val history = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/history"),
                    Argument.mapOf(String::class.java, Any::class.java)
                ).body()!!
                val approveEvent = (history["items"] as List<*>)
                    .mapNotNull { it as? Map<*, *> }
                    .first { it["eventType"] == CaseEventType.REVISION_APPROVED.name }

                approveEvent["actionDescription"] as String shouldContain "Setup Revision C (rev-1) was approved"
            }

            it("[404] fails when case not found") {
                mockAuth(Permission.CASES_WRITE, Permission.CASES_READ)

                shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/cases/NOPE/revisions/approve",
                            CaseRevisionRequestDto(revisionUid = "rev", revisionName = "Missing Case")
                        ),
                        Any::class.java
                    )
                }.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[403] denies access to case from another account") {
                mockAuth(Permission.CASES_WRITE, Permission.CASES_READ)

                val foreignCase = caseRepository.save(
                    Case(
                        code = "foreign-case-apr",
                        doctorFirstName = "Dr",
                        doctorLastName = "Foreign",
                        patientFirstName = "Jane",
                        patientLastName = "Roe",
                        accountUid = UUID.fromString("10000000-0000-0000-0000-000000000000"),
                        caseName = "Foreign Case"
                    )
                )

                shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/cases/${foreignCase.code}/revisions/approve",
                            CaseRevisionRequestDto(revisionUid = "rev", revisionName = "Foreign Revision")
                        ),
                        Any::class.java
                    )
                }.status shouldBe HttpStatus.FORBIDDEN
            }
        }

        describe("POST /v1/cases/{caseCode}/revisions/patient-share") {
            it("[204] records the share and returns it among the case patient links") {
                mockAuth(Permission.CASES_WRITE, Permission.CASES_READ)
                coEvery { storageService.regionOf(any()) } returns null

                val createdCase = caseService.create(
                    CaseDto(patientFirstName = "Pat", patientLastName = "Share", caseName = "Shared Case")
                )
                val revisionUid = UUID.randomUUID().toString()
                val body = CasePatientShareRequestDto(
                    ref = "pt-SHARED001",
                    filePaths = listOf("setup1.stl", "setup2.stl"),
                    revisionUid = revisionUid,
                    revisionName = "Revision 3",
                    expireAt = 1893456000000
                )

                val response = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/revisions/patient-share", body),
                    Any::class.java
                )
                response.status() shouldBe HttpStatus.NO_CONTENT

                val links = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/revisions/patient-shares"),
                    Argument.of(PatientSharedLinkListResponse::class.java)
                ).body()!!.items

                links.size shouldBe 1
                links[0].ref shouldBe "pt-SHARED001"
                links[0].revisionName shouldBe "Revision 3"
                links[0].revisionUid shouldBe revisionUid
                links[0].filePaths shouldBe listOf("setup1.stl", "setup2.stl")
                links[0].expiresAt?.toInstant() shouldBe Instant.ofEpochMilli(1893456000000)
                links[0].viewerLinkUrl shouldBe
                    "https://patient.smileinspector.io/?caseCode=${createdCase.code}&ref=pt-SHARED001"
            }

            it("[200] returns the share among the case application links") {
                mockAuth(Permission.CASES_WRITE, Permission.CASES_READ)
                coEvery { storageService.regionOf(any()) } returns null

                val createdCase = caseService.create(
                    CaseDto(patientFirstName = "App", patientLastName = "Links", caseName = "Links Case")
                )
                client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/cases/${createdCase.code}/revisions/patient-share",
                        CasePatientShareRequestDto(ref = "pt-LINKS001", filePaths = listOf("setup1.stl"))
                    ),
                    Any::class.java
                )

                val links = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/application-links"),
                    Argument.of(CaseApplicationLinksDto::class.java)
                ).body()!!

                links.appLink shouldBe "https://app.smileinspector.io/?caseCode=${createdCase.code}"
                links.viewerLink shouldBe "https://viewer.smileinspector.io/?caseCode=${createdCase.code}"
                links.patientViewerDomain shouldBe "patient.smileinspector.io"
                links.patientViewerLinks.map { it.ref } shouldBe listOf("pt-LINKS001")
                links.patientViewerLinks[0].filePaths shouldBe listOf("setup1.stl")
                links.patientViewerLinks[0].viewerLinkUrl shouldBe
                    "https://patient.smileinspector.io/?caseCode=${createdCase.code}&ref=pt-LINKS001"
            }

            it("[200] returns no revision data and the raw file paths when the share is not from a revision") {
                mockAuth(Permission.CASES_WRITE, Permission.CASES_READ)
                coEvery { storageService.regionOf(any()) } returns null

                val createdCase = caseService.create(
                    CaseDto(patientFirstName = "No", patientLastName = "Revision", caseName = "Fallback Case")
                )
                val body = CasePatientShareRequestDto(
                    ref = "pt-SHARED002",
                    filePaths = listOf("upper.stl", "lower.stl")
                )

                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/revisions/patient-share", body),
                    Any::class.java
                )

                val links = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/revisions/patient-shares"),
                    Argument.of(PatientSharedLinkListResponse::class.java)
                ).body()!!.items

                links.size shouldBe 1
                links[0].revisionName shouldBe null
                links[0].revisionUid shouldBe null
                links[0].filePaths shouldBe listOf("upper.stl", "lower.stl")
                links[0].expiresAt shouldBe null
            }

            it("[200] names the shared link but keeps file names out of the history message") {
                mockAuth(Permission.CASES_WRITE, Permission.CASES_READ)

                val createdCase = caseService.create(
                    CaseDto(patientFirstName = "Quiet", patientLastName = "History", caseName = "Quiet Case")
                )
                client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/cases/${createdCase.code}/revisions/patient-share",
                        CasePatientShareRequestDto(ref = "pt-SECRET", filePaths = listOf("upper.stl"))
                    ),
                    Any::class.java
                )

                val history = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/history"),
                    Argument.mapOf(String::class.java, Any::class.java)
                ).body()!!
                val shareEvent = (history["items"] as List<*>)
                    .mapNotNull { it as? Map<*, *> }
                    .first { it["eventType"] == CaseEventType.PATIENT_LINK_SHARED.name }
                val description = shareEvent["actionDescription"] as String

                description shouldContain "pt-SECRET"
                description shouldNotContain "upper.stl"
            }

            it("[404] fails when case not found") {
                mockAuth(Permission.CASES_WRITE, Permission.CASES_READ)

                shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/cases/NOPE/revisions/patient-share",
                            CasePatientShareRequestDto(ref = "pt-NOPE")
                        ),
                        Any::class.java
                    )
                }.status shouldBe HttpStatus.NOT_FOUND
            }
        }
    }

    private suspend fun createCase(caseName: String): Case {
        val created = caseService.create(CaseDto(patientFirstName = "Rev", patientLastName = "Owner", caseName = caseName))
        return caseRepository.findOneByCode(created.code).get()
    }

    private suspend fun storeFile(
        case: Case,
        key: String,
        updatedAt: OffsetDateTime,
        content: String,
        status: CaseFileStatus = CaseFileStatus.UPLOADED,
    ) {
        caseFileRepository.save(CaseFile.from(case, key).copy(status = status, updatedAt = updatedAt))
        coEvery {
            storageService.readFileOrNull(match { it.id == case.id }, CaseFile.getRemotePath(case, key))
        } returns content.trimIndent().toByteArray()
    }

    private fun findRevisions(caseCode: String): List<CaseRevisionDto> =
        client.toBlocking().exchange(
            HttpRequest.GET<Any>("/v1/cases/$caseCode/revisions"),
            Argument.of(CaseRevisionListResponse::class.java)
        ).body()!!.items

    @MockBean(StorageService::class)
    fun storageService(): StorageService = mockk()

    private fun mockAuth(vararg permissions: String) {
        val mockAuth = mockkClass(Authentication::class)
        every { mockAuth.name } returns "test-user"
        every { mockAuth.roles } returns permissions.toList() + Permission.VIEW_ALL_ACCOUNT_CASES
        every { mockAuth.attributes } returns mapOf(
            "userUid" to TEST_USER_UID,
            "accountUid" to TEST_ACCOUNT_UID,
        )
        every { securityService.authentication } returns Optional.of(mockAuth)
    }
}
