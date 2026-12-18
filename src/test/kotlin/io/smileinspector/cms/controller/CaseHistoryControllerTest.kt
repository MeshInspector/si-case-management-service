package io.smileinspector.cms.controller

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.micronaut.context.env.Environment
import io.micronaut.core.type.Argument
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.security.authentication.Authentication
import io.micronaut.security.utils.SecurityService
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.mockk.every
import io.mockk.mockkClass
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.CaseStatusDto
import io.smileinspector.cms.dto.PaginatedHistoryListResponse
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseEventType
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.service.CaseService
import io.smileinspector.cms.service.CaseStatusService
import java.util.*

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseHistoryControllerTest(
    @Client("/") private val client: HttpClient,
    private val caseService: CaseService,
    private val caseStatusService: CaseStatusService,
    private val caseRepository: CaseRepository,
    private val securityService: SecurityService,
    private val caseHistoryService: io.smileinspector.cms.service.CaseHistoryService,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()
        private val TEST_USER_UID = UUID.fromString("00000000-0000-0000-0000-000000000001")
        private val TEST_ACCOUNT_UID = UUID.fromString("00000000-0000-0000-0000-000000000002")
        init { postgres.start() }
    }

    init {
        register(postgres.instance.perProject())

        val authMock = mockkClass(Authentication::class)
        every { authMock.name } returns "test-user"
        every { authMock.roles } returns listOf(Permission.CASES_READ, Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
        every { authMock.attributes } returns mapOf(
            "userUid" to TEST_USER_UID,
            "accountUid" to TEST_ACCOUNT_UID,
        )
        every { securityService.authentication } returns Optional.of(authMock)

        describe("GET /v1/cases/{caseCode}/history") {
            it("[200] lists history for a case") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "History",
                    patientFirstName = "Alice",
                    patientLastName = "Smith",
                    caseName = "History Case 1"
                )
                val createdCase = caseService.create(caseDto)

                caseStatusService.updateStatus(createdCase.code, CaseStatusDto(status = "IN_PROGRESS"))

                val request = HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/history")
                val response = client.toBlocking().exchange(request, Argument.mapOf(String::class.java, Any::class.java))
                val body = response.body()

                response.status() shouldBe HttpStatus.OK
                body shouldNotBe null

                val items = body["items"] as List<*>
                items.size shouldBe 2 // CASE_CREATED and STATUS_CHANGED

                val eventTypes = items.mapNotNull { (it as? Map<*, *>)?.get("eventType") as? String }
                eventTypes.contains(CaseEventType.CASE_CREATED.name) shouldBe true
                eventTypes.contains(CaseEventType.STATUS_CHANGED.name) shouldBe true
            }

            it("[200] filters by eventType and actorUid and returns one item") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "HistoryFilter",
                    patientFirstName = "Bob",
                    patientLastName = "Marley",
                    caseName = "History Case Filter"
                )
                val createdCase = caseService.create(caseDto)

                // Second history event to check
                caseStatusService.updateStatus(createdCase.code, CaseStatusDto(status = "IN_PROGRESS"))

                val request = HttpRequest.GET<Any>(
                    "/v1/cases/${createdCase.code}/history?eventType=${CaseEventType.CASE_CREATED.name}&actorUid=$TEST_USER_UID"
                )
                val response = client.toBlocking().exchange(request, Argument.mapOf(String::class.java, Any::class.java))
                val body = response.body()

                response.status() shouldBe HttpStatus.OK
                body shouldNotBe null

                val items = body["items"] as List<*>
                items.size shouldBe 1

                val item = items.first() as Map<*, *>
                item["eventType"] shouldBe CaseEventType.CASE_CREATED.name
                item["actorUid"] shouldBe TEST_USER_UID.toString()
            }

            it("[200] returns empty list for a case with no history") {
                val case = Case(
                    code = "h${UUID.randomUUID().toString().substring(0, 8)}",
                    doctorFirstName = "Dr",
                    doctorLastName = "Empty",
                    patientFirstName = "No",
                    patientLastName = "Events",
                    externalId = "ref-empty",
                    accountUid = UUID.fromString("00000000-0000-0000-0000-000000000002")
                )
                caseRepository.save(case)

                val request = HttpRequest.GET<Any>("/v1/cases/${case.code}/history")
                val response = client.toBlocking().exchange(request, Argument.mapOf(String::class.java, Any::class.java))
                val body = response.body()

                response.status() shouldBe HttpStatus.OK
                body shouldNotBe null

                val items = body["items"] as List<*>
                items.shouldBeEmpty()

                val totalCount = (body["totalCount"] as Number).toLong()
                totalCount shouldBe 0L
            }

            it("[200] does not return internal history items") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Internal",
                    patientFirstName = "Eve",
                    patientLastName = "Hidden",
                    caseName = "History Case Internal"
                )
                val createdCase = caseService.create(caseDto)

                caseHistoryService.logCaseUpdatedInternal(createdCase, mutableMapOf("field" to "value"))

                val request = HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/history")
                val response = client.toBlocking().exchange(request, Argument.mapOf(String::class.java, Any::class.java))
                val body = response.body()

                response.status() shouldBe HttpStatus.OK
                body shouldNotBe null

                val items = body["items"] as List<*>
                // Only CASE_CREATED should be visible
                items.size shouldBe 1

                val eventTypes = items.mapNotNull { (it as? Map<*, *>)?.get("eventType") as? String }
                eventTypes.contains(CaseEventType.CASE_UPDATED.name) shouldBe false
                eventTypes.contains(CaseEventType.CASE_CREATED.name) shouldBe true
            }

            it("[404] returns NOT_FOUND for non-existent case") {
                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.GET<Any>("/v1/cases/non-existent-case/history")
                    client.toBlocking().exchange(request, Argument.mapOf(String::class.java, Any::class.java))
                }.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[200] applies sorting only for 'createdAt' and defaults to DESC otherwise") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Sort",
                    patientFirstName = "Charlie",
                    patientLastName = "Brown",
                    caseName = "History Case Sort"
                )
                val createdCase = caseService.create(caseDto)

                caseStatusService.updateStatus(createdCase.code, CaseStatusDto(status = "IN_PROGRESS"))

                //should return ASC
                var request = HttpRequest.GET<Any>(
                    "/v1/cases/${createdCase.code}/history?sort=createdAt,asc"
                )
                var response = client.toBlocking().exchange(
                    request,
                    Argument.of(PaginatedHistoryListResponse::class.java)
                )
                var body = response.body()!!
                response.status() shouldBe HttpStatus.OK

                val itemsAsc = body.items
                val ascDates = itemsAsc.map { it.createdAt }
                ascDates.first() shouldBe ascDates.minOrNull()

                //should ignore other columns and return default DESC
                request = HttpRequest.GET<Any>(
                    "/v1/cases/${createdCase.code}/history?sort=actorFullName,asc"
                )
                response = client.toBlocking().exchange(
                    request,
                    Argument.of(PaginatedHistoryListResponse::class.java)
                )
                body = response.body()!!
                response.status() shouldBe HttpStatus.OK

                val itemsDesc = body.items
                val descDates = itemsDesc.map { it.createdAt }
                descDates.first() shouldBe descDates.maxOrNull()
            }

            it("[200] applies filtering by searchTerm") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Sort",
                    patientFirstName = "Charlie",
                    patientLastName = "Brown",
                    caseName = "History Case Sort"
                )
                val createdCase = caseService.create(caseDto)

                caseStatusService.updateStatus(createdCase.code, CaseStatusDto(status = "IN_PROGRESS"))

                var request = HttpRequest.GET<Any>(
                    "/v1/cases/${createdCase.code}/history?searchTerm=${createdCase.doctorLastName}"
                )
                var response = client.toBlocking().exchange(
                    request,
                    Argument.of(PaginatedHistoryListResponse::class.java)
                )
                var body = response.body()!!
                response.status() shouldBe HttpStatus.OK
                body.items.size shouldBe 1
                body.items.first().actorFullName shouldBe "Test User"
            }

            it("[200] returns formatted messages for sync events") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Sync",
                    patientFirstName = "Test",
                    patientLastName = "Sync",
                    caseName = "Sync Case"
                )
                val createdCase = caseService.create(caseDto)
                val case = caseRepository.findOneByCode(createdCase.code).get()

                caseHistoryService.logSyncStarted(case)
                caseHistoryService.logSyncCompleted(case)

                val request = HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/history")
                val response = client.toBlocking().exchange(
                    request,
                    Argument.of(PaginatedHistoryListResponse::class.java)
                )
                val body = response.body()

                response.status() shouldBe HttpStatus.OK
                body.items.size shouldBe 3

                val syncStartedItem = body.items.find { it.eventType == CaseEventType.SYNC_STARTED.toString() }
                syncStartedItem shouldNotBe null
                syncStartedItem!!.actionDescription shouldBe "Case locked by Test User (synchronization started)."

                val syncCompletedItem = body.items.find { it.eventType == CaseEventType.SYNC_COMPLETED.toString() }
                syncCompletedItem shouldNotBe null
                syncCompletedItem!!.actionDescription shouldBe "Case unlocked by Test User (synchronization completed)."
            }

        }

        describe("POST /v1/cases/{caseCode}/workflow-job-events") {
            fun jobEvent(caseCode: String, body: Map<String, Any?>) = client.toBlocking().exchange(
                HttpRequest.POST("/v1/cases/$caseCode/workflow-job-events", body),
                String::class.java
            )

            it("[204] logs a started and a failed job with the caller as the actor") {
                val createdCase = caseService.create(
                    CaseDto(
                        doctorFirstName = "Dr",
                        doctorLastName = "Jobs",
                        patientFirstName = "Job",
                        patientLastName = "Events",
                        caseName = "Job Events Case"
                    )
                )
                val jobId = UUID.randomUUID()

                jobEvent(
                    createdCase.code,
                    mapOf("event" to "STARTED", "jobType" to "SEGMENTATION", "jobId" to jobId)
                ).status shouldBe HttpStatus.NO_CONTENT
                jobEvent(
                    createdCase.code,
                    mapOf("event" to "FAILED", "jobType" to "CBCT_SEGMENTATION", "jobId" to jobId, "error" to "Segmentation aborted")
                ).status shouldBe HttpStatus.NO_CONTENT

                val body = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/history"),
                    Argument.of(PaginatedHistoryListResponse::class.java)
                ).body()
                val started = body.items.single { it.eventType == CaseEventType.AI_JOB_STARTED.name }
                started.actionDescription shouldBe "AI segmentation job was started by Test User."
                started.actorUid shouldBe TEST_USER_UID
                body.items.single { it.eventType == CaseEventType.AI_JOB_FAILED.name }.actionDescription shouldBe
                    "AI CBCT segmentation job of Test User failed: Segmentation aborted"
            }

            it("[204] names a final position job in the history") {
                val createdCase = caseService.create(
                    CaseDto(
                        doctorFirstName = "Dr",
                        doctorLastName = "Jobs",
                        patientFirstName = "Job",
                        patientLastName = "Final",
                        caseName = "Job Final Position Case"
                    )
                )

                jobEvent(
                    createdCase.code,
                    mapOf("event" to "STARTED", "jobType" to "FINAL_POSITION", "jobId" to UUID.randomUUID())
                ).status shouldBe HttpStatus.NO_CONTENT

                val body = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/history"),
                    Argument.of(PaginatedHistoryListResponse::class.java)
                ).body()
                body.items.single { it.eventType == CaseEventType.AI_JOB_STARTED.name }.actionDescription shouldBe
                    "AI final position job was started by Test User."
            }

            it("[400] refuses an event outside the fixed list") {
                val createdCase = caseService.create(
                    CaseDto(
                        doctorFirstName = "Dr",
                        doctorLastName = "Jobs",
                        patientFirstName = "Job",
                        patientLastName = "Unknown",
                        caseName = "Job Unknown Case"
                    )
                )

                shouldThrow<HttpClientResponseException> {
                    jobEvent(
                        createdCase.code,
                        mapOf("event" to "PAUSED", "jobType" to "SEGMENTATION", "jobId" to UUID.randomUUID())
                    )
                }.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[404] answers NOT_FOUND for an unknown case") {
                shouldThrow<HttpClientResponseException> {
                    jobEvent(
                        "no-such-case",
                        mapOf("event" to "STARTED", "jobType" to "SEGMENTATION", "jobId" to UUID.randomUUID())
                    )
                }.status shouldBe HttpStatus.NOT_FOUND
            }
        }
    }
}
