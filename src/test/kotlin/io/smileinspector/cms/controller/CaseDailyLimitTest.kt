package io.smileinspector.cms.controller

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.shouldBe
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
import io.smileinspector.cms.client.dto.AccountLimitsDto
import io.smileinspector.cms.config.CaseTableCleaner
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.limits.AccountLimitsProvider
import io.smileinspector.cms.mock.MockUsersApiClient
import io.smileinspector.cms.repository.CaseRepository
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Optional
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseDailyLimitTest(
    val caseRepository: CaseRepository,
    val caseTableCleaner: CaseTableCleaner,
    val securityService: SecurityService,
    val accountLimitsProvider: AccountLimitsProvider,
    @Client("/") val client: HttpClient,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()
        private val ACCOUNT_UID = MockUsersApiClient.CURRENT_ACCOUNT_UID

        init {
            postgres.start()
        }
    }

    private lateinit var defaultAuthentication: Optional<Authentication>

    private val newCaseBody = mapOf(
        "patientFirstName" to "Jane",
        "patientLastName" to "Doe",
        "caseName" to "Aligners",
    )

    private fun createCase() =
        client.toBlocking().exchange(HttpRequest.POST("/v1/cases", newCaseBody), Any::class.java)

    private fun createCaseExpectingConflict(): Map<String, Any> {
        val exception = shouldThrow<HttpClientResponseException> { createCase() }
        exception.status shouldBe HttpStatus.CONFLICT
        return exception.response.getBody(Argument.mapOf(String::class.java, Any::class.java)).get()
    }

    private suspend fun saveCase(code: String, createdAt: OffsetDateTime, deleted: Boolean = false) =
        caseRepository.save(
            Case(
                code = code,
                doctorFirstName = "Dr",
                doctorLastName = "Who",
                patientFirstName = "Jane",
                patientLastName = "Doe",
                accountUid = ACCOUNT_UID,
                caseName = "Existing",
                createdAt = createdAt,
                updatedAt = createdAt,
                deleted = deleted,
            )
        )

    private suspend fun accountCaseCount() =
        caseRepository.countCreatedSinceIncludingDeleted(ACCOUNT_UID, OffsetDateTime.now(ZoneOffset.UTC).minusYears(1))

    init {
        register(postgres.instance.perProject())

        beforeSpec {
            defaultAuthentication = securityService.authentication
        }

        beforeEach {
            caseTableCleaner.deleteAllCasesIncludingDeleted()
            MockUsersApiClient.reset()
            accountLimitsProvider.invalidateAll()
        }

        afterEach {
            every { securityService.authentication } returns defaultAuthentication
            MockUsersApiClient.reset()
            accountLimitsProvider.invalidateAll()
            caseTableCleaner.deleteAllCasesIncludingDeleted()
        }

        describe("POST /v1/cases with maxCasesPerAccountPerDay") {
            it("[409] rejects a case once the daily limit is reached") {
                MockUsersApiClient.accountLimits = AccountLimitsDto(maxCasesPerAccountPerDay = 1)
                createCase().status shouldBe HttpStatus.CREATED

                val body = createCaseExpectingConflict()

                body["code"] shouldBe "LIMIT_EXCEEDED"
                body["limit"] shouldBe "maxCasesPerAccountPerDay"
                body["max"] shouldBe 1
                body["current"] shouldBe 1
                accountCaseCount() shouldBe 1L
            }

            it("[409] counts cases deleted today") {
                MockUsersApiClient.accountLimits = AccountLimitsDto(maxCasesPerAccountPerDay = 1)
                saveCase("deleted-today", OffsetDateTime.now(ZoneOffset.UTC), deleted = true)

                createCaseExpectingConflict()["current"] shouldBe 1
            }

            it("[201] ignores cases created before the start of the UTC day") {
                MockUsersApiClient.accountLimits = AccountLimitsDto(maxCasesPerAccountPerDay = 1)
                saveCase("yesterday", OffsetDateTime.now(ZoneOffset.UTC).minusDays(1))

                createCase().status shouldBe HttpStatus.CREATED
            }

            it("[201] root admin bypasses the limit") {
                MockUsersApiClient.accountLimits = AccountLimitsDto(maxCasesPerAccountPerDay = 0)
                val rootAuth = mockkClass(Authentication::class)
                every { rootAuth.name } returns "root"
                every { rootAuth.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { rootAuth.attributes } returns mapOf(
                    "userUid" to MockUsersApiClient.CURRENT_USER_UID,
                    "accountUid" to ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(rootAuth)

                createCase().status shouldBe HttpStatus.CREATED
                MockUsersApiClient.accountLimitsCalls shouldBe 0
            }

            it("[201] creates the case when limits cannot be fetched") {
                MockUsersApiClient.accountLimitsFailure = RuntimeException("UMS is down")

                createCase().status shouldBe HttpStatus.CREATED
            }

            it("[201] does not wait for a hanging UMS and backs off after a failure") {
                MockUsersApiClient.accountLimitsDelayMs = 20_000

                val startedAt = System.nanoTime()
                createCase().status shouldBe HttpStatus.CREATED
                createCase().status shouldBe HttpStatus.CREATED
                val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000

                (elapsedMs < 8_000) shouldBe true
                MockUsersApiClient.accountLimitsCalls shouldBe 1
            }

            it("[201] unlimited when the limit is null") {
                MockUsersApiClient.accountLimits = AccountLimitsDto(maxCasesPerAccountPerDay = null)
                saveCase("today", OffsetDateTime.now(ZoneOffset.UTC))

                createCase().status shouldBe HttpStatus.CREATED
            }

            it("fetches limits once per account while cached") {
                MockUsersApiClient.accountLimits = AccountLimitsDto(maxCasesPerAccountPerDay = 100)

                createCase()
                createCase()

                MockUsersApiClient.accountLimitsCalls shouldBe 1
            }
        }
    }
}
