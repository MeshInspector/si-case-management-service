package io.smileinspector.cms.controller

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment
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
import io.smileinspector.cms.config.CaseTableCleaner
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseChargeableDto
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.CopyCaseRequestDto
import io.smileinspector.cms.dto.PaginatedCasesListResponse
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.mock.MockUsersApiClient
import io.smileinspector.cms.region.RegionRestrictedAccountsProvider
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.service.REGION_RESTRICTED_ACCESS_ATTR
import java.time.OffsetDateTime
import java.util.Optional
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class RegionRestrictedAccessControllerTest(
    @Client("/") private val client: HttpClient,
    private val caseTableCleaner: CaseTableCleaner,
    private val caseRepository: CaseRepository,
    private val securityService: SecurityService,
    private val regionRestrictedAccountsProvider: RegionRestrictedAccountsProvider,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()
        private val STAFF_USER_UID = UUID.fromString("00000000-0000-0000-0000-000000000001")
        private val STAFF_ACCOUNT_UID = UUID.fromString("00000000-0000-0000-0000-000000000002")
        private val US_ACCOUNT_UID = UUID.fromString("00000000-0000-0000-0000-0000000000a5")
        private val OTHER_ACCOUNT_UID = UUID.fromString("00000000-0000-0000-0000-0000000000b7")

        init {
            postgres.start()
        }
    }

    private lateinit var defaultAuthentication: Optional<Authentication>

    private fun authenticate(roles: List<String>, accountUid: UUID, regionRestricted: Boolean) {
        val auth = mockkClass(Authentication::class)
        every { auth.name } returns "staff"
        every { auth.roles } returns roles
        every { auth.attributes } returns mapOf(
            "userUid" to STAFF_USER_UID,
            "accountUid" to accountUid,
            "accountName" to "Staff",
            REGION_RESTRICTED_ACCESS_ATTR to regionRestricted,
        )
        every { securityService.authentication } returns Optional.of(auth)
    }

    private val rootRoles = listOf(
        Permission.ROOT_ADMIN,
        Permission.VIEW_ALL_ACCOUNT_CASES,
        Permission.CASES_READ,
        Permission.CASES_WRITE,
    )

    private fun authenticateAsRestrictedRoot() = authenticate(rootRoles, STAFF_ACCOUNT_UID, regionRestricted = true)

    private fun authenticateAsUnrestrictedRoot() = authenticate(rootRoles, STAFF_ACCOUNT_UID, regionRestricted = false)

    private suspend fun saveCase(code: String, accountUid: UUID): Case {
        val now = OffsetDateTime.now()
        return caseRepository.save(
            Case(
                code = code,
                createdAt = now,
                updatedAt = now,
                doctorFirstName = "Dr",
                doctorLastName = "Smith",
                patientFirstName = "John",
                patientLastName = "Doe",
                accountUid = accountUid,
                caseName = "Case $code",
            )
        )
    }

    private fun statusOf(request: HttpRequest<*>): HttpStatus =
        try {
            client.toBlocking().exchange(request, String::class.java).status
        } catch (e: HttpClientResponseException) {
            e.status
        }

    private fun listCodes(query: String = ""): List<String> =
        client.toBlocking()
            .retrieve(HttpRequest.GET<Any>("/v1/cases$query"), PaginatedCasesListResponse::class.java)
            .items.map { it.code }

    private fun caseDto(accountUid: UUID) = CaseDto(
        doctorFirstName = "Dr",
        doctorLastName = "Smith",
        patientFirstName = "John",
        patientLastName = "Doe",
        caseName = "New case",
        accountUid = accountUid,
    )

    init {
        register(postgres.instance.perProject())

        beforeSpec {
            defaultAuthentication = securityService.authentication
        }

        beforeTest {
            caseTableCleaner.deleteAllCasesIncludingDeleted()
            MockUsersApiClient.reset()
            MockUsersApiClient.regionRestrictedAccountUids = listOf(US_ACCOUNT_UID)
            regionRestrictedAccountsProvider.invalidateAll()
        }

        afterTest {
            every { securityService.authentication } returns defaultAuthentication
            MockUsersApiClient.reset()
            regionRestrictedAccountsProvider.invalidateAll()
        }

        describe("restricted root admin") {
            it("is denied case scoped endpoints of a case in a restricted account") {
                val usCase = saveCase("US-1", US_ACCOUNT_UID)
                authenticateAsRestrictedRoot()

                statusOf(HttpRequest.GET<Any>("/v1/cases/${usCase.code}")) shouldBe HttpStatus.FORBIDDEN
                statusOf(HttpRequest.GET<Any>("/v1/cases/${usCase.code}/files")) shouldBe HttpStatus.FORBIDDEN
                statusOf(HttpRequest.GET<Any>("/v1/cases/${usCase.code}/comments")) shouldBe HttpStatus.FORBIDDEN
                statusOf(HttpRequest.GET<Any>("/v1/cases/${usCase.code}/history")) shouldBe HttpStatus.FORBIDDEN
                statusOf(HttpRequest.GET<Any>("/v1/cases/${usCase.code}/lock")) shouldBe HttpStatus.FORBIDDEN
                statusOf(HttpRequest.POST("/v1/cases/${usCase.code}/lock", "")) shouldBe HttpStatus.FORBIDDEN
                statusOf(HttpRequest.POST("/v1/cases/${usCase.code}/sync", "")) shouldBe HttpStatus.FORBIDDEN
                statusOf(HttpRequest.PUT("/v1/cases/${usCase.code}/chargeable", CaseChargeableDto(false))) shouldBe HttpStatus.FORBIDDEN
                statusOf(HttpRequest.POST("/v1/cases/${usCase.code}/exports/reset", "")) shouldBe HttpStatus.FORBIDDEN
            }

            it("keeps access to cases of other accounts") {
                val otherCase = saveCase("OTHER-1", OTHER_ACCOUNT_UID)
                authenticateAsRestrictedRoot()

                statusOf(HttpRequest.GET<Any>("/v1/cases/${otherCase.code}")) shouldBe HttpStatus.OK
                statusOf(HttpRequest.GET<Any>("/v1/cases/${otherCase.code}/files")) shouldBe HttpStatus.OK
                statusOf(HttpRequest.PUT("/v1/cases/${otherCase.code}/chargeable", CaseChargeableDto(false))) shouldBe HttpStatus.OK
            }

            it("cannot create a case in a restricted account or copy a case into it") {
                val otherCase = saveCase("OTHER-2", OTHER_ACCOUNT_UID)
                authenticateAsRestrictedRoot()

                statusOf(HttpRequest.POST("/v1/cases", caseDto(US_ACCOUNT_UID))) shouldBe HttpStatus.FORBIDDEN
                statusOf(
                    HttpRequest.POST("/v1/cases/${otherCase.code}/copy", CopyCaseRequestDto(US_ACCOUNT_UID))
                ) shouldBe HttpStatus.FORBIDDEN
                statusOf(HttpRequest.POST("/v1/cases", caseDto(OTHER_ACCOUNT_UID))) shouldBe HttpStatus.CREATED
            }

            it("does not see cases of restricted accounts in case lists") {
                saveCase("US-L", US_ACCOUNT_UID)
                saveCase("OTHER-L", OTHER_ACCOUNT_UID)
                authenticateAsRestrictedRoot()

                listCodes() shouldContainExactlyInAnyOrder listOf("OTHER-L")
                listCodes("?accountUids=$US_ACCOUNT_UID") shouldContainExactlyInAnyOrder emptyList()
                listCodes("?accountUids=$US_ACCOUNT_UID&accountUids=$OTHER_ACCOUNT_UID") shouldContainExactlyInAnyOrder listOf("OTHER-L")
            }

            it("is denied when the restricted accounts cannot be loaded") {
                val otherCase = saveCase("OTHER-3", OTHER_ACCOUNT_UID)
                MockUsersApiClient.regionRestrictedAccountsFailure = IllegalStateException("UMS down")
                authenticateAsRestrictedRoot()

                statusOf(HttpRequest.GET<Any>("/v1/cases/${otherCase.code}")) shouldBe HttpStatus.FORBIDDEN
            }
        }

        describe("restricted root admin of a restricted account") {
            it("keeps access to the cases of its own account only") {
                val ownCase = saveCase("US-OWN", US_ACCOUNT_UID)
                val otherUsAccountUid = UUID.randomUUID()
                val otherUsCase = saveCase("US-FOREIGN", otherUsAccountUid)
                MockUsersApiClient.regionRestrictedAccountUids = listOf(US_ACCOUNT_UID, otherUsAccountUid)
                authenticate(rootRoles, US_ACCOUNT_UID, regionRestricted = true)

                statusOf(HttpRequest.GET<Any>("/v1/cases/${ownCase.code}")) shouldBe HttpStatus.OK
                statusOf(HttpRequest.GET<Any>("/v1/cases/${ownCase.code}/files")) shouldBe HttpStatus.OK
                statusOf(HttpRequest.GET<Any>("/v1/cases/${otherUsCase.code}")) shouldBe HttpStatus.FORBIDDEN
                listCodes() shouldContainExactlyInAnyOrder listOf("US-OWN")
            }
        }

        describe("unrestricted root admin") {
            it("reaches cases of a restricted account without asking for the restricted accounts") {
                val usCase = saveCase("US-2", US_ACCOUNT_UID)
                authenticateAsUnrestrictedRoot()

                statusOf(HttpRequest.GET<Any>("/v1/cases/${usCase.code}")) shouldBe HttpStatus.OK
                statusOf(HttpRequest.GET<Any>("/v1/cases/${usCase.code}/files")) shouldBe HttpStatus.OK
                MockUsersApiClient.regionRestrictedAccountsCalls shouldBe 0
            }

            it("sees cases of every account in case lists") {
                saveCase("US-L", US_ACCOUNT_UID)
                saveCase("OTHER-L", OTHER_ACCOUNT_UID)
                authenticateAsUnrestrictedRoot()

                listCodes() shouldContainExactlyInAnyOrder listOf("US-L", "OTHER-L")
            }
        }

        describe("non-root user with the flag") {
            it("keeps access to the cases of its own restricted account") {
                val usCase = saveCase("US-3", US_ACCOUNT_UID)
                authenticate(
                    listOf(Permission.VIEW_ALL_ACCOUNT_CASES, Permission.CASES_READ, Permission.CASES_WRITE),
                    US_ACCOUNT_UID,
                    regionRestricted = true,
                )

                statusOf(HttpRequest.GET<Any>("/v1/cases/${usCase.code}")) shouldBe HttpStatus.OK
                MockUsersApiClient.regionRestrictedAccountsCalls shouldBe 0
            }
        }
    }
}
