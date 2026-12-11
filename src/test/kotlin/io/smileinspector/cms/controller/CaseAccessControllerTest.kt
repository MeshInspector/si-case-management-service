package io.smileinspector.cms.controller

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.micronaut.context.env.Environment
import io.micronaut.core.annotation.Introspected
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.security.authentication.Authentication
import io.micronaut.security.utils.SecurityService
import io.micronaut.serde.annotation.Serdeable
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.mockk.every
import io.mockk.mockkClass
import io.smileinspector.cms.config.CaseTableCleaner
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseAccessRequestDto
import io.smileinspector.cms.dto.CaseAccessSubjectDto
import io.smileinspector.cms.dto.CaseGroupAccessDto
import io.smileinspector.cms.dto.CaseUserAccessDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseAccess
import io.smileinspector.cms.mock.MockUsersApiClient
import io.smileinspector.cms.repository.CaseAccessRepository
import io.smileinspector.cms.repository.CaseRepository
import java.util.Optional
import java.util.UUID

@Serdeable
@Introspected
data class AccessListBody(val items: List<CaseAccessSubjectDto> = emptyList())

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseAccessControllerTest(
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

        init {
            postgres.start()
        }
    }

    private fun mockAuth(vararg permissions: String, accountUid: UUID = TEST_ACCOUNT_UID) {
        val auth = mockkClass(Authentication::class)
        every { auth.name } returns "test-user"
        every { auth.roles } returns permissions.toList()
        every { auth.attributes } returns mapOf(
            "userUid" to TEST_USER_UID,
            "accountUid" to accountUid,
        )
        every { securityService.authentication } returns Optional.of(auth)
    }

    private fun newCase(code: String, accountUid: UUID = TEST_ACCOUNT_UID, createdByUid: UUID? = null) = Case(
        code = code,
        patientFirstName = "Jane",
        patientLastName = "Doe",
        accountUid = accountUid,
        caseName = "Case $code",
        createdByUid = createdByUid,
    )

    private fun listAccess(code: String): AccessListBody = client.toBlocking().retrieve(
        HttpRequest.GET<Any>("/v1/cases/$code/access"),
        AccessListBody::class.java,
    )

    private fun listAccessJson(code: String): String =
        client.toBlocking().retrieve(HttpRequest.GET<Any>("/v1/cases/$code/access"), String::class.java)

    init {
        register(postgres.instance.perProject())

        afterEach {
            MockUsersApiClient.reset()
            caseAccessRepository.deleteAll()
            caseTableCleaner.deleteAllCasesIncludingDeleted()
        }

        describe("POST /v1/cases/{code}/access") {
            it("[204] grants a user and groups access, persisting case_access rows") {
                mockAuth(Permission.VIEW_ALL_ACCOUNT_CASES)
                val case = caseRepository.save(newCase("grant-1"))
                val targetUser = UUID.randomUUID()
                val groupA = UUID.randomUUID()

                val request = HttpRequest.POST(
                    "/v1/cases/${case.code}/access",
                    CaseAccessRequestDto(userUid = targetUser, groupUids = listOf(groupA)),
                )
                val response = client.toBlocking().exchange(request, Any::class.java)

                response.status() shouldBe HttpStatus.NO_CONTENT
                caseAccessRepository.existsByCaseIdAndUserUid(case.id, targetUser) shouldBe true
                caseAccessRepository.existsByCaseIdAndGroupUid(case.id, groupA) shouldBe true
            }

            it("[403] denies a caller who neither created the case nor has view_all_account_cases") {
                mockAuth(Permission.CASES_READ, Permission.CASES_WRITE)
                val case = caseRepository.save(newCase("grant-403", createdByUid = UUID.randomUUID()))
                caseAccessRepository.save(CaseAccess(caseId = case.id, userUid = TEST_USER_UID))

                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/${case.code}/access",
                        CaseAccessRequestDto(userUid = UUID.randomUUID()),
                    )
                    client.toBlocking().exchange(request, Any::class.java)
                }.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[204] lets the case creator grant access without view_all_account_cases") {
                mockAuth(Permission.CASES_WRITE)
                val case = caseRepository.save(newCase("grant-creator", createdByUid = TEST_USER_UID))
                caseAccessRepository.save(CaseAccess(caseId = case.id, userUid = TEST_USER_UID))
                val targetUser = UUID.randomUUID()
                val targetGroup = UUID.randomUUID()

                val response = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/cases/${case.code}/access",
                        CaseAccessRequestDto(userUid = targetUser, groupUids = listOf(targetGroup)),
                    ),
                    Any::class.java,
                )

                response.status() shouldBe HttpStatus.NO_CONTENT
                caseAccessRepository.existsByCaseIdAndUserUid(case.id, targetUser) shouldBe true
                caseAccessRepository.existsByCaseIdAndGroupUid(case.id, targetGroup) shouldBe true
            }

            it("[403] denies granting access to a case from another account") {
                mockAuth(Permission.VIEW_ALL_ACCOUNT_CASES)
                val foreignCase = caseRepository.save(newCase("grant-foreign", accountUid = UUID.randomUUID()))

                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/${foreignCase.code}/access",
                        CaseAccessRequestDto(userUid = UUID.randomUUID()),
                    )
                    client.toBlocking().exchange(request, Any::class.java)
                }.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[404] when the case does not exist") {
                mockAuth(Permission.VIEW_ALL_ACCOUNT_CASES)

                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/NOPE/access",
                        CaseAccessRequestDto(userUid = UUID.randomUUID()),
                    )
                    client.toBlocking().exchange(request, Any::class.java)
                }.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[400] when neither userUid nor groupUids is provided") {
                mockAuth(Permission.VIEW_ALL_ACCOUNT_CASES)
                val case = caseRepository.save(newCase("grant-400"))

                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases/${case.code}/access", CaseAccessRequestDto())
                    client.toBlocking().exchange(request, Any::class.java)
                }.status shouldBe HttpStatus.BAD_REQUEST
            }
        }

        describe("GET /v1/cases/{code}/access") {
            it("[200] lists users and groups in one response, tagged by type") {
                mockAuth(Permission.VIEW_ALL_ACCOUNT_CASES)
                val case = caseRepository.save(newCase("list-1"))
                val targetUser = UUID.randomUUID()
                client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/cases/${case.code}/access",
                        CaseAccessRequestDto(
                            userUid = targetUser,
                            groupUids = listOf(MockUsersApiClient.KNOWN_GROUP_UID),
                        ),
                    ),
                    Any::class.java,
                )

                val items = listAccess(case.code).items
                items.size shouldBe 2

                val user = items.filterIsInstance<CaseUserAccessDto>().single()
                user.userUid shouldBe targetUser
                user.firstName shouldBe "Test"
                user.lastName shouldBe "User"
                user.email shouldBe "test.user@example.com"
                user.createdByUserUid shouldBe TEST_USER_UID

                val group = items.filterIsInstance<CaseGroupAccessDto>().single()
                group.groupUid shouldBe MockUsersApiClient.KNOWN_GROUP_UID
                group.groupName shouldBe MockUsersApiClient.KNOWN_GROUP_NAME
                group.createdByUserUid shouldBe TEST_USER_UID
            }

            it("[200] serializes each subtype with only its own fields") {
                mockAuth(Permission.VIEW_ALL_ACCOUNT_CASES)
                val userOnlyCase = caseRepository.save(newCase("json-user"))
                val groupOnlyCase = caseRepository.save(newCase("json-group"))
                caseAccessRepository.save(CaseAccess(caseId = userOnlyCase.id, userUid = UUID.randomUUID()))
                caseAccessRepository.save(
                    CaseAccess(caseId = groupOnlyCase.id, groupUid = MockUsersApiClient.KNOWN_GROUP_UID)
                )

                val userJson = listAccessJson(userOnlyCase.code)
                userJson shouldContain "\"type\":\"USER\""
                userJson shouldContain "\"email\""
                userJson shouldNotContain "groupUid"
                userJson shouldNotContain "groupName"
                userJson.windowed(6).count { it == "\"type\"" } shouldBe 1

                val groupJson = listAccessJson(groupOnlyCase.code)
                groupJson shouldContain "\"type\":\"GROUP\""
                groupJson shouldContain "\"groupName\""
                groupJson shouldNotContain "userUid"
                groupJson shouldNotContain "email"
            }

            it("[200] returns a null groupName for a group not resolvable from users-api") {
                mockAuth(Permission.VIEW_ALL_ACCOUNT_CASES)
                val case = caseRepository.save(newCase("list-unknown"))
                val unknownGroup = UUID.randomUUID()
                client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/cases/${case.code}/access",
                        CaseAccessRequestDto(groupUids = listOf(unknownGroup)),
                    ),
                    Any::class.java,
                )

                val items = listAccess(case.code).items
                items.size shouldBe 1
                val group = items[0].shouldBeInstanceOf<CaseGroupAccessDto>()
                group.groupUid shouldBe unknownGroup
                group.groupName shouldBe null
            }

            it("[200] returns an empty list when nothing is granted") {
                mockAuth(Permission.VIEW_ALL_ACCOUNT_CASES)
                val case = caseRepository.save(newCase("list-empty"))

                listAccess(case.code).items shouldBe emptyList()
            }

            it("[200] lists access for a CASES_READ caller with direct access to the case") {
                mockAuth(Permission.CASES_READ)
                val case = caseRepository.save(newCase("list-read"))
                caseAccessRepository.save(CaseAccess(caseId = case.id, userUid = TEST_USER_UID))

                val items = listAccess(case.code).items
                items.size shouldBe 1
                items[0].shouldBeInstanceOf<CaseUserAccessDto>().userUid shouldBe TEST_USER_UID
            }

            it("[403] denies a caller whose permission is not allowed on the endpoint") {
                mockAuth(Permission.CASES_WRITE)
                val case = caseRepository.save(newCase("list-403p"))

                shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/cases/${case.code}/access"),
                        Any::class.java,
                    )
                }.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[403] denies a CASES_READ caller without access to the case") {
                mockAuth(Permission.CASES_READ)
                val case = caseRepository.save(newCase("list-403r"))

                shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/cases/${case.code}/access"),
                        Any::class.java,
                    )
                }.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[404] when the case does not exist") {
                mockAuth(Permission.VIEW_ALL_ACCOUNT_CASES)

                shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/cases/NOPE/access"),
                        Any::class.java,
                    )
                }.status shouldBe HttpStatus.NOT_FOUND
            }
        }

        describe("DELETE /v1/cases/{code}/access") {
            it("[204] lets the case creator revoke access without view_all_account_cases") {
                mockAuth(Permission.CASES_WRITE)
                val case = caseRepository.save(newCase("revoke-creator", createdByUid = TEST_USER_UID))
                val targetUser = UUID.randomUUID()
                val targetGroup = UUID.randomUUID()
                caseAccessRepository.saveAll(
                    listOf(
                        CaseAccess(caseId = case.id, userUid = TEST_USER_UID),
                        CaseAccess(caseId = case.id, userUid = targetUser),
                        CaseAccess(caseId = case.id, groupUid = targetGroup),
                    )
                )

                val response = client.toBlocking().exchange(
                    HttpRequest.DELETE(
                        "/v1/cases/${case.code}/access",
                        CaseAccessRequestDto(userUid = targetUser, groupUids = listOf(targetGroup)),
                    ),
                    Any::class.java,
                )

                response.status() shouldBe HttpStatus.NO_CONTENT
                caseAccessRepository.existsByCaseIdAndUserUid(case.id, targetUser) shouldBe false
                caseAccessRepository.existsByCaseIdAndGroupUid(case.id, targetGroup) shouldBe false
                caseAccessRepository.existsByCaseIdAndUserUid(case.id, TEST_USER_UID) shouldBe true
            }

            it("[400] refuses to revoke the caller's own access") {
                mockAuth(Permission.VIEW_ALL_ACCOUNT_CASES)
                val case = caseRepository.save(newCase("revoke-self"))
                caseAccessRepository.save(CaseAccess(caseId = case.id, userUid = TEST_USER_UID))

                shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.DELETE(
                            "/v1/cases/${case.code}/access",
                            CaseAccessRequestDto(userUid = TEST_USER_UID),
                        ),
                        Any::class.java,
                    )
                }.status shouldBe HttpStatus.BAD_REQUEST

                caseAccessRepository.existsByCaseIdAndUserUid(case.id, TEST_USER_UID) shouldBe true
            }

            it("[403] denies a caller who neither created the case nor has view_all_account_cases") {
                mockAuth(Permission.CASES_WRITE)
                val case = caseRepository.save(newCase("revoke-403", createdByUid = UUID.randomUUID()))
                val targetUser = UUID.randomUUID()
                caseAccessRepository.saveAll(
                    listOf(
                        CaseAccess(caseId = case.id, userUid = TEST_USER_UID),
                        CaseAccess(caseId = case.id, userUid = targetUser),
                    )
                )

                shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.DELETE(
                            "/v1/cases/${case.code}/access",
                            CaseAccessRequestDto(userUid = targetUser),
                        ),
                        Any::class.java,
                    )
                }.status shouldBe HttpStatus.FORBIDDEN

                caseAccessRepository.existsByCaseIdAndUserUid(case.id, targetUser) shouldBe true
            }

            it("[204] revokes access, removing case_access rows") {
                mockAuth(Permission.VIEW_ALL_ACCOUNT_CASES)
                val case = caseRepository.save(newCase("revoke-1"))
                val targetUser = UUID.randomUUID()
                val groupA = UUID.randomUUID()
                client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/cases/${case.code}/access",
                        CaseAccessRequestDto(userUid = targetUser, groupUids = listOf(groupA)),
                    ),
                    Any::class.java,
                )

                val response = client.toBlocking().exchange(
                    HttpRequest.DELETE(
                        "/v1/cases/${case.code}/access",
                        CaseAccessRequestDto(userUid = targetUser, groupUids = listOf(groupA)),
                    ),
                    Any::class.java,
                )

                response.status() shouldBe HttpStatus.NO_CONTENT
                caseAccessRepository.existsByCaseIdAndUserUid(case.id, targetUser) shouldBe false
                caseAccessRepository.existsByCaseIdAndGroupUid(case.id, groupA) shouldBe false
            }
        }
    }
}
