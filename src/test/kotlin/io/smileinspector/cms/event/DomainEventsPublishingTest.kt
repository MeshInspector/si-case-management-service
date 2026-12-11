package io.smileinspector.cms.event

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.micronaut.context.env.Environment
import io.micronaut.core.type.Argument
import io.micronaut.http.HttpRequest
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.json.JsonMapper
import io.micronaut.json.tree.JsonNode
import io.micronaut.security.authentication.Authentication
import io.micronaut.security.utils.SecurityService
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.micronaut.transaction.annotation.Transactional
import io.mockk.every
import io.mockk.mockkClass
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.CaseRevisionRejectRequestDto
import io.smileinspector.cms.dto.CaseRevisionRequestDto
import io.smileinspector.cms.dto.CaseStatusDto
import io.smileinspector.cms.dto.FilePathsRequestDto
import io.smileinspector.cms.dto.PresignedUrlResponseDto
import io.smileinspector.cms.dto.UploadCompleteFileDto
import io.smileinspector.cms.dto.UploadsCompleteDto
import io.smileinspector.cms.dto.UploadsCompleteExtendedDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.mock.MockUsersApiClient
import io.smileinspector.cms.mock.RecordingEventBridgeClient
import io.smileinspector.cms.service.CaseService
import jakarta.inject.Singleton
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequestEntry
import java.util.Optional
import java.util.UUID

@Singleton
open class RollingBackEventPublisher(private val domainEvents: DomainEventPublisher) {
    @Transactional
    open suspend fun publishAndFail(case: Case) {
        domainEvents.caseFilesChanged(case)
        throw IllegalStateException("rollback")
    }
}

@MicronautTest(transactional = false, environments = [Environment.TEST])
class DomainEventsPublishingTest(
    @Client("/") private val client: HttpClient,
    private val caseService: CaseService,
    private val securityService: SecurityService,
    private val eventBridgeClient: RecordingEventBridgeClient,
    private val jsonMapper: JsonMapper,
    private val rollingBackEventPublisher: RollingBackEventPublisher,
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

        beforeTest {
            mockAuth()
            eventBridgeClient.entries.clear()
        }

        describe("case created") {
            it("publishes case.created") {
                val response = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases", CaseDto(patientFirstName = "John", patientLastName = "Doe", caseName = "Created")),
                    String::class.java,
                )

                response.status.code shouldBe 201
                val entry = eventBridgeClient.entries.single()
                entry.detailType() shouldBe "case.created"
                val caseCode = detailOf(entry)["data"]["caseCode"].stringValue
                caseService.findOneByCode(caseCode).isPresent shouldBe true
            }

            it("publishes case.created for the target account when a case is copied") {
                val case = createCase()
                mockAuth(Permission.ROOT_ADMIN)
                val targetAccountUid = UUID.fromString("20000000-0000-0000-0000-000000000000")

                post("/v1/cases/${case.code}/copy", mapOf("targetAccountUid" to targetAccountUid))

                val entry = eventBridgeClient.entries.single()
                entry.detailType() shouldBe "case.created"
                val detail = detailOf(entry)
                detail["accountUid"].stringValue shouldBe targetAccountUid.toString()
                detail["data"]["caseCode"].stringValue shouldNotBe case.code
            }
        }

        describe("revisions") {
            it("publishes revision.approved") {
                val case = createCase()

                post("/v1/cases/${case.code}/revisions/approve", CaseRevisionRequestDto("not-a-uuid-1", "Revision A"))

                val entry = eventBridgeClient.entries.single()
                entry.detailType() shouldBe "revision.approved"
                val detail = detailOf(entry)
                detail["data"]["caseCode"].stringValue shouldBe case.code
                detail["data"]["revisionUid"].stringValue shouldBe "not-a-uuid-1"
                detail["data"]["initiatedBy"].stringValue shouldBe "Test User"
                detail["data"]["initiatedByUid"].stringValue shouldBe MockUsersApiClient.CURRENT_USER_UID.toString()
            }

            it("publishes revision.rejected with the initiator and comment") {
                val case = createCase()

                post(
                    "/v1/cases/${case.code}/revisions/reject",
                    CaseRevisionRejectRequestDto("rev-2", "Revision B", comment = "Fix the bite")
                )

                val entry = eventBridgeClient.entries.single()
                entry.detailType() shouldBe "revision.rejected"
                val data = detailOf(entry)["data"]
                data["caseCode"].stringValue shouldBe case.code
                data["revisionUid"].stringValue shouldBe "rev-2"
                data["initiatedBy"].stringValue shouldBe "Test User"
                data["initiatedByUid"].stringValue shouldBe MockUsersApiClient.CURRENT_USER_UID.toString()
                data["comment"].stringValue shouldBe "Fix the bite"
            }

            it("publishes revision.rejected without a comment") {
                val case = createCase()

                post("/v1/cases/${case.code}/revisions/reject", CaseRevisionRejectRequestDto("rev-3", "Revision C"))

                val data = detailOf(eventBridgeClient.entries.single())["data"]
                data["initiatedBy"].stringValue shouldBe "Test User"
                (data["comment"]?.isNull ?: true) shouldBe true
            }
        }

        describe("case status") {
            it("publishes case.status.changed with the previous status") {
                val case = createCase()
                put("/v1/cases/${case.code}/status", CaseStatusDto("In Progress"))
                eventBridgeClient.entries.clear()

                put("/v1/cases/${case.code}/status", CaseStatusDto("Done"))

                val entry = eventBridgeClient.entries.single()
                entry.detailType() shouldBe "case.status.changed"
                val data = detailOf(entry)["data"]
                data["caseCode"].stringValue shouldBe case.code
                data["fromStatus"].stringValue shouldBe "In Progress"
                data["toStatus"].stringValue shouldBe "Done"
            }

            it("publishes a null fromStatus for the first status") {
                val case = createCase()

                put("/v1/cases/${case.code}/status", CaseStatusDto("In Progress"))

                detailOf(eventBridgeClient.entries.single())["data"]["fromStatus"].isNull shouldBe true
            }

            it("does not publish when the status is unchanged") {
                val case = createCase()
                put("/v1/cases/${case.code}/status", CaseStatusDto("In Progress"))
                eventBridgeClient.entries.clear()

                put("/v1/cases/${case.code}/status", CaseStatusDto("In Progress"))

                eventBridgeClient.entries.shouldBeEmpty()
            }
        }

        describe("case lock") {
            it("publishes case.locked with the locking user") {
                val case = createCase()

                post("/v1/cases/${case.code}/lock", "")

                val entry = eventBridgeClient.entries.single()
                entry.detailType() shouldBe "case.locked"
                val data = detailOf(entry)["data"]
                data["caseCode"].stringValue shouldBe case.code
                data["userUid"].stringValue shouldBe TEST_USER_UID.toString()
            }

            it("does not publish when the case is already locked by the same user") {
                val case = createCase()
                post("/v1/cases/${case.code}/lock", "")
                eventBridgeClient.entries.clear()

                post("/v1/cases/${case.code}/lock", "")

                eventBridgeClient.entries.shouldBeEmpty()
            }

            it("publishes case.unlocked with the unlocking user") {
                val case = createCase()
                post("/v1/cases/${case.code}/lock", "")
                eventBridgeClient.entries.clear()

                delete("/v1/cases/${case.code}/lock")

                val entry = eventBridgeClient.entries.single()
                entry.detailType() shouldBe "case.unlocked"
                val data = detailOf(entry)["data"]
                data["caseCode"].stringValue shouldBe case.code
                data["userUid"].stringValue shouldBe TEST_USER_UID.toString()
            }

            it("does not publish when an unlocked case is unlocked") {
                val case = createCase()

                delete("/v1/cases/${case.code}/lock")

                eventBridgeClient.entries.shouldBeEmpty()
            }
        }

        describe("case files changed") {
            it("publishes case.files.changed when uploads complete") {
                val case = createCase()
                val fileUid = startUpload(case, "a.stl")

                post("/v1/cases/${case.code}/uploads/complete", UploadsCompleteDto(listOf(fileUid)))

                val entry = eventBridgeClient.entries.single()
                entry.detailType() shouldBe "case.files.changed"
                detailOf(entry)["data"]["caseCode"].stringValue shouldBe case.code
            }

            it("publishes case.files.changed when extended uploads complete") {
                val case = createCase()
                val fileUid = startUpload(case, "b.stl")

                post(
                    "/v1/cases/${case.code}/uploads/complete-extended",
                    UploadsCompleteExtendedDto(listOf(UploadCompleteFileDto(uid = fileUid, fileSize = 10, checksum = "cs"))),
                )

                eventBridgeClient.entries.single().detailType() shouldBe "case.files.changed"
            }

            it("does not publish when no uploaded file matches") {
                val case = createCase()

                post("/v1/cases/${case.code}/uploads/complete", UploadsCompleteDto(listOf(UUID.randomUUID())))

                eventBridgeClient.entries.shouldBeEmpty()
            }
        }

        describe("envelope") {
            it("sends to the domain-events bus with the account and a fresh event id") {
                val case = createCase()

                post("/v1/cases/${case.code}/revisions/approve", CaseRevisionRequestDto("rev", "Revision"))

                val entry = eventBridgeClient.entries.single()
                entry.eventBusName() shouldBe "domain-events"
                entry.source() shouldBe "case-management-service"
                val detail = detailOf(entry)
                detail["accountUid"].stringValue shouldBe TEST_ACCOUNT_UID.toString()
                detail["version"].intValue shouldBe 1
                UUID.fromString(detail["eventId"].stringValue) shouldNotBe null
            }

            it("does not publish when the transaction rolls back") {
                val case = createCase()

                shouldThrow<IllegalStateException> { rollingBackEventPublisher.publishAndFail(case) }

                eventBridgeClient.entries.shouldBeEmpty()
            }
        }
    }

    private suspend fun createCase(): Case {
        val case = caseService.create(CaseDto(patientFirstName = "John", patientLastName = "Doe", caseName = "Events"))
        eventBridgeClient.entries.clear()
        return case
    }

    private fun startUpload(case: Case, path: String): UUID {
        val response = client.toBlocking().exchange(
            HttpRequest.POST("/v1/cases/${case.code}/uploads/presigned-urls", FilePathsRequestDto(filePaths = setOf(path))),
            Argument.listOf(PresignedUrlResponseDto::class.java),
        )
        return response.body().shouldHaveSize(1).single().uid
    }

    private fun post(uri: String, body: Any) {
        client.toBlocking().exchange(HttpRequest.POST(uri, body), String::class.java)
    }

    private fun put(uri: String, body: Any) {
        client.toBlocking().exchange(HttpRequest.PUT(uri, body), String::class.java)
    }

    private fun delete(uri: String) {
        client.toBlocking().exchange(HttpRequest.DELETE<Any>(uri), String::class.java)
    }

    private fun detailOf(entry: PutEventsRequestEntry): JsonNode =
        jsonMapper.readValue(entry.detail(), JsonNode::class.java)

    private fun mockAuth(vararg extraPermissions: String) {
        val mockAuth = mockkClass(Authentication::class)
        every { mockAuth.name } returns "test-user"
        every { mockAuth.roles } returns listOf(Permission.CASES_WRITE, Permission.CASES_READ, Permission.VIEW_ALL_ACCOUNT_CASES) + extraPermissions
        every { mockAuth.attributes } returns mapOf(
            "userUid" to TEST_USER_UID,
            "accountUid" to TEST_ACCOUNT_UID,
            "accountName" to "Test Account",
        )
        every { securityService.authentication } returns Optional.of(mockAuth)
    }
}
