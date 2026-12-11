package io.smileinspector.cms.controller

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment
import io.micronaut.data.model.Pageable
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientException
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.security.authentication.Authentication
import io.micronaut.security.utils.SecurityService
import io.micronaut.serde.annotation.Serdeable
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.mockk.every
import io.mockk.mockkClass
import io.smileinspector.cms.config.CaseTableCleaner
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.client.BillingApiClient
import io.smileinspector.cms.client.MetricsApiClient
import io.smileinspector.cms.client.dto.PerformOperationResponseDto
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseMeteredAction
import io.smileinspector.cms.dto.CaseMeteredActionResponseDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseEventType
import io.smileinspector.cms.mock.MockBillingApiClient
import io.smileinspector.cms.mock.MockMetricsApiClient
import io.smileinspector.cms.repository.CaseHistoryRepository
import io.smileinspector.cms.repository.CaseRepository
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.Optional
import java.util.UUID

@Serdeable
private data class MeteredActionTestBody(val action: String, val idempotencyKey: String? = null)

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseActionsControllerTest(
    val caseRepository: CaseRepository,
    private val caseTableCleaner: CaseTableCleaner,
    val caseHistoryRepository: CaseHistoryRepository,
    val securityService: SecurityService,
    @Client("/") val client: HttpClient,
    val billingApiClient: BillingApiClient,
    val metricsApiClient: MetricsApiClient,
) : DescribeSpec() {
    private val billingMock: MockBillingApiClient = billingApiClient as MockBillingApiClient
    private val metricsMock: MockMetricsApiClient = metricsApiClient as MockMetricsApiClient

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

        lateinit var case: Case

        beforeEach {
            billingMock.reset()
            metricsMock.reset()

            val authMock = mockkClass(Authentication::class)
            every { authMock.name } returns "test-user"
            every { authMock.roles } returns listOf(
                Permission.ALLOW_AI_CBCT_SEGMENTATION,
                Permission.ALLOW_MODEL_PREPARATION,
                Permission.VIEW_ALL_ACCOUNT_CASES,
            )
            every { authMock.attributes } returns mapOf(
                "userUid" to TEST_USER_UID,
                "accountUid" to TEST_ACCOUNT_UID,
                "accountName" to "Test Account",
            )
            every { securityService.authentication } returns Optional.of(authMock)

            case = caseRepository.save(
                Case(
                    code = "action-case-1",
                    doctorFirstName = "Dr",
                    doctorLastName = "Who",
                    patientFirstName = "Pat",
                    patientLastName = "Ient",
                    caseName = "Action case",
                    caseType = "Retainer",
                    accountUid = TEST_ACCOUNT_UID,
                )
            )
        }

        afterEach {
            caseTableCleaner.deleteAllCasesIncludingDeleted()
        }

        describe("POST /v1/cases/{code}/metered-actions") {
            it("[200] charges MODEL_PREPARATION as cloud:MODEL_PREPARATION") {
                val request = HttpRequest.POST(
                    "/v1/cases/${case.code}/metered-actions",
                    MeteredActionTestBody(action = "MODEL_PREPARATION")
                )
                val response = client.toBlocking().exchange(request, CaseMeteredActionResponseDto::class.java)

                response.status() shouldBe HttpStatus.OK
                response.body().billing.charges[0].action shouldBe CaseMeteredAction.MODEL_PREPARATION
                billingMock.capturedRequests.single().operationCode shouldBe "cloud:MODEL_PREPARATION"
                caseHistoryRepository.findAllByCaseCode(case.code, Pageable.unpaged()).toList()
                    .count { it.eventType == CaseEventType.MODEL_PREPARATION_PERFORMED } shouldBe 1
                metricsMock.capturedRequests.single().items.single().metricName shouldBe "model_preparation"
            }

            it("[200] charges billing, writes history and reports a metric for AI_CBCT_SEGMENTATION") {
                billingMock.nextResponse = PerformOperationResponseDto(
                    chargedCredits = BigDecimal("0.00"),
                    balanceAfter = BigDecimal("42.00"),
                )

                val request = HttpRequest.POST(
                    "/v1/cases/${case.code}/metered-actions",
                    MeteredActionTestBody(action = "AI_CBCT_SEGMENTATION")
                )
                val response = client.toBlocking().exchange(request, CaseMeteredActionResponseDto::class.java)

                response.status() shouldBe HttpStatus.OK
                val body = response.body()
                body.case.code shouldBe case.code
                body.billing.charges.size shouldBe 1
                body.billing.charges[0].action shouldBe CaseMeteredAction.AI_CBCT_SEGMENTATION
                body.billing.charges[0].chargedCredits shouldBe BigDecimal("0.00")
                body.billing.charges[0].balanceAfter shouldBe BigDecimal("42.00")

                billingMock.capturedRequests.size shouldBe 1
                billingMock.capturedRequests[0].operationCode shouldBe "ai:CBCT_SEGMENTATION"
                billingMock.capturedRequests[0].sourceReference shouldBe case.code
                billingMock.capturedRequests[0].idempotencyKey
                    .startsWith("ai:CBCT_SEGMENTATION:${case.code}:") shouldBe true

                val historyPage = caseHistoryRepository.findAllByCaseCode(case.code, Pageable.unpaged())
                val actionEvents = historyPage.toList()
                    .filter { it.eventType == CaseEventType.AI_CBCT_SEGMENTATION_PERFORMED }
                actionEvents.size shouldBe 1
                actionEvents[0].actorUid shouldBe TEST_USER_UID

                metricsMock.capturedRequests.size shouldBe 1
                val items = metricsMock.capturedRequests[0].items
                items.size shouldBe 1
                items[0].serviceName shouldBe "cms-api"
                items[0].serviceVersion shouldBe "1.0.0"
                items[0].metricName shouldBe "ai_cbct_segmentation"
                items[0].metricValue shouldBe 1.0
                items[0].customFields shouldBe mapOf("caseCode" to case.code)
            }

            it("[200] hands billing the caller's idempotency key") {
                val request = HttpRequest.POST(
                    "/v1/cases/${case.code}/metered-actions",
                    MeteredActionTestBody(action = "AI_CBCT_SEGMENTATION", idempotencyKey = "workflow-jobs:job-1")
                )
                client.toBlocking().exchange(request, CaseMeteredActionResponseDto::class.java)

                billingMock.capturedRequests.single().idempotencyKey shouldBe "workflow-jobs:job-1"
            }

            it("[200] logs and counts a retry with the same idempotency key once, still asking billing") {
                repeat(2) {
                    val request = HttpRequest.POST(
                        "/v1/cases/${case.code}/metered-actions",
                        MeteredActionTestBody(action = "AI_CBCT_SEGMENTATION", idempotencyKey = "workflow-jobs:job-2")
                    )
                    client.toBlocking().exchange(request, CaseMeteredActionResponseDto::class.java)
                }

                billingMock.capturedRequests.size shouldBe 2
                metricsMock.capturedRequests.size shouldBe 1
                caseHistoryRepository.findAllByCaseCode(case.code, Pageable.unpaged()).toList()
                    .count { it.eventType == CaseEventType.AI_CBCT_SEGMENTATION_PERFORMED } shouldBe 1
            }

            it("[200] still succeeds when the metrics API fails") {
                metricsMock.failure = HttpClientException("metrics down")

                val request = HttpRequest.POST(
                    "/v1/cases/${case.code}/metered-actions",
                    MeteredActionTestBody(action = "AI_CBCT_SEGMENTATION")
                )
                val response = client.toBlocking().exchange(request, CaseMeteredActionResponseDto::class.java)

                response.status() shouldBe HttpStatus.OK
                billingMock.capturedRequests.size shouldBe 1

                val historyPage = caseHistoryRepository.findAllByCaseCode(case.code, Pageable.unpaged())
                historyPage.toList()
                    .count { it.eventType == CaseEventType.AI_CBCT_SEGMENTATION_PERFORMED } shouldBe 1
            }

            it("[403] fails for an action the user has no permission for") {
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/${case.code}/metered-actions",
                        MeteredActionTestBody(action = "AI_FINAL_POSITION")
                    )
                    client.toBlocking().exchange(request, CaseMeteredActionResponseDto::class.java)
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
                billingMock.capturedRequests.size shouldBe 0
                metricsMock.capturedRequests.size shouldBe 0
            }

            it("[404] returns NOT_FOUND when the case does not exist") {
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/non-existing-case/metered-actions",
                        MeteredActionTestBody(action = "AI_CBCT_SEGMENTATION")
                    )
                    client.toBlocking().exchange(request, CaseMeteredActionResponseDto::class.java)
                }
                exception.status shouldBe HttpStatus.NOT_FOUND
                billingMock.capturedRequests.size shouldBe 0
                metricsMock.capturedRequests.size shouldBe 0
            }

            it("[400] fails on an unknown action") {
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/${case.code}/metered-actions",
                        MeteredActionTestBody(action = "AI_MRI_SEGMENTATION")
                    )
                    client.toBlocking().exchange(request, CaseMeteredActionResponseDto::class.java)
                }
                exception.status shouldBe HttpStatus.BAD_REQUEST
                billingMock.capturedRequests.size shouldBe 0
            }

            it("[423] fails when the case is locked by another user") {
                val differentUserUid = UUID.fromString("00000000-0000-0000-0000-000000000094")
                caseRepository.update(
                    caseRepository.findOneByCode(case.code).get().copy(
                        isLocked = true,
                        lockedByUid = differentUserUid,
                        lockedAt = OffsetDateTime.now(),
                    )
                )

                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/${case.code}/metered-actions",
                        MeteredActionTestBody(action = "AI_CBCT_SEGMENTATION")
                    )
                    client.toBlocking().exchange(request, CaseMeteredActionResponseDto::class.java)
                }
                exception.status shouldBe HttpStatus.LOCKED
                billingMock.capturedRequests.size shouldBe 0
            }

            it("[403] fails for a case of another account") {
                val foreignCase = caseRepository.save(
                    Case(
                        code = "action-foreign-1",
                        doctorFirstName = "Dr",
                        doctorLastName = "Alien",
                        patientFirstName = "X",
                        patientLastName = "Y",
                        caseName = "Foreign case",
                        accountUid = UUID.fromString("10000000-0000-0000-0000-000000000000"),
                    )
                )

                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/${foreignCase.code}/metered-actions",
                        MeteredActionTestBody(action = "AI_CBCT_SEGMENTATION")
                    )
                    client.toBlocking().exchange(request, CaseMeteredActionResponseDto::class.java)
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
                billingMock.capturedRequests.size shouldBe 0
            }

            it("[502] maps a billing client error to BAD_GATEWAY and records nothing") {
                billingMock.failure = HttpClientResponseException(
                    "Insufficient balance",
                    HttpResponse.status<Any>(HttpStatus.PAYMENT_REQUIRED)
                )

                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/${case.code}/metered-actions",
                        MeteredActionTestBody(action = "AI_CBCT_SEGMENTATION")
                    )
                    client.toBlocking().exchange(request, CaseMeteredActionResponseDto::class.java)
                }
                exception.status shouldBe HttpStatus.BAD_GATEWAY
                billingMock.capturedRequests.size shouldBe 1
                metricsMock.capturedRequests.size shouldBe 0

                val historyPage = caseHistoryRepository.findAllByCaseCode(case.code, Pageable.unpaged())
                historyPage.toList()
                    .count { it.eventType == CaseEventType.AI_CBCT_SEGMENTATION_PERFORMED } shouldBe 0
            }
        }
    }
}
