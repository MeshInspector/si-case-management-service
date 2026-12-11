package io.smileinspector.cms.controller

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment
import io.micronaut.http.HttpRequest
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.security.authentication.Authentication
import io.micronaut.security.utils.SecurityService
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.mockk.every
import io.mockk.mockkClass
import io.smileinspector.cms.config.CaseTableCleaner
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseAccessRequestDto
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.CaseResponse
import io.smileinspector.cms.dto.PaginatedCasesListResponse
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseAccess
import io.smileinspector.cms.mock.MockUsersApiClient
import io.smileinspector.cms.repository.CaseAccessRepository
import io.smileinspector.cms.repository.CaseRepository
import java.util.Optional
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseGroupVisibilityTest(
    val caseRepository: CaseRepository,
    private val caseTableCleaner: CaseTableCleaner,
    val caseAccessRepository: CaseAccessRepository,
    val securityService: SecurityService,
    @Client("/") val client: HttpClient,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()
        private val TEST_USER_UID = MockUsersApiClient.CURRENT_USER_UID
        private val TEST_ACCOUNT_UID = MockUsersApiClient.CURRENT_ACCOUNT_UID
        private val OTHER_GROUP_UID: UUID = UUID.fromString("00000000-0000-0000-0000-0000000000b2")

        init {
            postgres.start()
        }
    }

    private fun mockAuth(vararg permissions: String, userUid: UUID = TEST_USER_UID) {
        val auth = mockkClass(Authentication::class)
        every { auth.name } returns "test-user"
        every { auth.roles } returns permissions.toList()
        every { auth.attributes } returns mapOf(
            "userUid" to userUid,
            "accountUid" to TEST_ACCOUNT_UID,
            "accountName" to "Test Account",
        )
        every { securityService.authentication } returns Optional.of(auth)
    }

    private fun createCase(caseName: String): CaseResponse = client.toBlocking().retrieve(
        HttpRequest.POST(
            "/v1/cases",
            CaseDto(patientFirstName = "Jane", patientLastName = "Doe", caseName = caseName),
        ),
        CaseResponse::class.java,
    )

    private fun listedCaseCodes(): List<String> = client.toBlocking().retrieve(
        HttpRequest.GET<Any>("/v1/cases?page=0&size=50"),
        PaginatedCasesListResponse::class.java,
    ).items.map { it.code }

    private fun newCase(code: String) = Case(
        code = code,
        patientFirstName = "Jane",
        patientLastName = "Doe",
        accountUid = TEST_ACCOUNT_UID,
        caseName = "Case $code",
    )

    init {
        register(postgres.instance.perProject())

        afterEach {
            MockUsersApiClient.reset()
            caseAccessRepository.deleteAll()
            caseTableCleaner.deleteAllCasesIncludingDeleted()
        }

        describe("POST /v1/cases") {
            it("grants access to the creator and to every group they belong to") {
                MockUsersApiClient.assignGroups(MockUsersApiClient.KNOWN_GROUP_UID, OTHER_GROUP_UID)
                mockAuth(Permission.CASES_WRITE)

                val created = createCase("auto-assign")
                val case = caseRepository.findOneByCode(created.code).get()

                case.createdByUid shouldBe TEST_USER_UID

                val rows = caseAccessRepository.findByCaseIdOrderByCreatedAt(case.id)
                rows.mapNotNull { it.userUid } shouldContainExactlyInAnyOrder listOf(TEST_USER_UID)
                rows.mapNotNull { it.groupUid } shouldContainExactlyInAnyOrder
                    listOf(MockUsersApiClient.KNOWN_GROUP_UID, OTHER_GROUP_UID)
                rows.all { it.createdByUserUid == TEST_USER_UID } shouldBe true
            }

            it("grants access only to the creator when they belong to no group") {
                mockAuth(Permission.CASES_WRITE)

                val created = createCase("auto-assign-no-groups")
                val case = caseRepository.findOneByCode(created.code).get()

                val rows = caseAccessRepository.findByCaseIdOrderByCreatedAt(case.id)
                rows.size shouldBe 1
                rows[0].userUid shouldBe TEST_USER_UID
            }
        }

        describe("GET /v1/cases for a caller without view_all_account_cases") {
            it("lists cases granted to one of the caller's groups") {
                MockUsersApiClient.assignGroups(MockUsersApiClient.KNOWN_GROUP_UID)
                val groupCase = caseRepository.save(newCase("via-group"))
                val foreignCase = caseRepository.save(newCase("not-mine"))
                caseAccessRepository.save(
                    CaseAccess(caseId = groupCase.id, groupUid = MockUsersApiClient.KNOWN_GROUP_UID)
                )
                caseAccessRepository.save(
                    CaseAccess(caseId = foreignCase.id, groupUid = OTHER_GROUP_UID)
                )
                mockAuth(Permission.CASES_READ)

                listedCaseCodes() shouldBe listOf("via-group")
            }

            it("stops listing a case once the group grant is revoked") {
                MockUsersApiClient.assignGroups(MockUsersApiClient.KNOWN_GROUP_UID)
                val groupCase = caseRepository.save(newCase("revoked-group"))
                caseAccessRepository.save(
                    CaseAccess(caseId = groupCase.id, groupUid = MockUsersApiClient.KNOWN_GROUP_UID)
                )

                mockAuth(Permission.VIEW_ALL_ACCOUNT_CASES)
                client.toBlocking().exchange(
                    HttpRequest.DELETE(
                        "/v1/cases/${groupCase.code}/access",
                        CaseAccessRequestDto(groupUids = listOf(MockUsersApiClient.KNOWN_GROUP_UID)),
                    ),
                    Any::class.java,
                )

                mockAuth(Permission.CASES_READ)
                listedCaseCodes() shouldBe emptyList()
            }

            it("returns an empty list for a caller with no groups and no grants") {
                caseRepository.save(newCase("unreachable"))
                mockAuth(Permission.CASES_READ)

                listedCaseCodes() shouldBe emptyList()
            }
        }
    }
}
