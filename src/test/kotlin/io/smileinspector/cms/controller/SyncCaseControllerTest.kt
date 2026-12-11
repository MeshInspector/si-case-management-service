package io.smileinspector.cms.controller

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.shouldBe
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
import io.smileinspector.cms.dto.LockStateDto
import io.smileinspector.cms.dto.SyncingCasesResponse
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.service.CaseService
import io.smileinspector.cms.service.RESTRICTED_CASE_CODE_ATTR
import java.time.OffsetDateTime
import java.util.Optional
import java.util.UUID

@MicronautTest(transactional = false, environments = ["test"])
class SyncCaseControllerTest(
    @Client("/") private val client: HttpClient,
    private val caseService: CaseService,
    private val caseRepository: CaseRepository,
    private val securityService: SecurityService,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()

        init {
            postgres.start()
        }
    }

    init {
        register(postgres.instance.perProject())

        describe("POST /v1/cases/{code}/sync") {
            it("[200] successfully starts sync for a case") {
                val userUid = UUID.randomUUID()
                val mockAuth = mockkClass(Authentication::class)
                every { mockAuth.attributes } returns mapOf(
                    "userUid" to userUid,
                    "accountUid" to UUID.randomUUID()
                )
                every { mockAuth.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth)

                val caseDto = CaseDto(
                    patientFirstName = "John",
                    patientLastName = "Doe",
                    caseName = "Test Case"
                )
                val case = caseService.create(caseDto)

                val request = HttpRequest.POST<Any>("/v1/cases/${case.code}/sync", "")
                val response = client.toBlocking().exchange(request, LockStateDto::class.java)

                response.status() shouldBe HttpStatus.OK
                response.body()?.isSyncing shouldBe true
                response.body()?.isSyncedByCurrentUser shouldBe false
            }

            it("[200] successfully starts sync for a case for the second time by the same user turing isSyncedByCurrentUser into true") {
                val userUid = UUID.randomUUID()
                val mockAuth = mockkClass(Authentication::class)
                every { mockAuth.attributes } returns mapOf(
                    "userUid" to userUid,
                    "accountUid" to UUID.randomUUID()
                )
                every { mockAuth.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth)

                val caseDto = CaseDto(
                    patientFirstName = "John",
                    patientLastName = "Doe",
                    caseName = "Test Case"
                )
                val case = caseService.create(caseDto)

                val request = HttpRequest.POST<Any>("/v1/cases/${case.code}/sync", "")
                client.toBlocking().exchange(request, LockStateDto::class.java)
                val response = client.toBlocking().exchange(request, LockStateDto::class.java)

                response.status() shouldBe HttpStatus.OK
                response.body()?.isSyncing shouldBe true
                response.body()?.isSyncedByCurrentUser shouldBe true
            }

            it("[423] fails to start sync for a locked case by another user") {
                val user1Uid = UUID.randomUUID()
                val user2Uid = UUID.randomUUID()

                val mockAuth1 = mockkClass(Authentication::class)
                every { mockAuth1.attributes } returns mapOf(
                    "userUid" to user1Uid,
                    "accountUid" to UUID.randomUUID()
                )
                every { mockAuth1.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth1)

                val caseDto = CaseDto(
                    patientFirstName = "John",
                    patientLastName = "Doe",
                    caseName = "Test Case"
                )
                val case = caseService.create(caseDto)

                val lockRequest = HttpRequest.POST("/v1/cases/${case.code}/lock", "")
                client.toBlocking().exchange(lockRequest, LockStateDto::class.java)

                val mockAuth2 = mockkClass(Authentication::class)
                every { mockAuth2.attributes } returns mapOf(
                    "userUid" to user2Uid,
                    "accountUid" to UUID.randomUUID()
                )
                every { mockAuth2.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth2)

                val exception = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST<Any>("/v1/cases/${case.code}/sync", ""),
                        LockStateDto::class.java
                    )
                }
                exception.status shouldBe HttpStatus.LOCKED
            }

            it("[403] fails to start sync for a case that's already being synced by another user") {
                val user1Uid = UUID.randomUUID()
                val user2Uid = UUID.randomUUID()

                val mockAuth1 = mockkClass(Authentication::class)
                every { mockAuth1.attributes } returns mapOf(
                    "userUid" to user1Uid,
                    "accountUid" to UUID.randomUUID()
                )
                every { mockAuth1.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth1)

                val caseDto = CaseDto(
                    patientFirstName = "John",
                    patientLastName = "Doe",
                    caseName = "Test Case"
                )
                val case = caseService.create(caseDto)

                client.toBlocking().exchange(
                    HttpRequest.POST<Any>("/v1/cases/${case.code}/sync", ""),
                    LockStateDto::class.java
                )

                val mockAuth2 = mockkClass(Authentication::class)
                every { mockAuth2.attributes } returns mapOf(
                    "userUid" to user2Uid,
                    "accountUid" to UUID.randomUUID()
                )
                every { mockAuth2.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth2)

                val exception = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST<Any>("/v1/cases/${case.code}/sync", ""),
                        LockStateDto::class.java
                    )
                }
                exception.status shouldBe HttpStatus.LOCKED
            }
        }

        describe("DELETE /v1/cases/{code}/sync") {
            it("[200] successfully stops sync for a case") {
                val userUid = UUID.randomUUID()
                val mockAuth = mockkClass(Authentication::class)
                every { mockAuth.attributes } returns mapOf(
                    "userUid" to userUid,
                    "accountUid" to UUID.randomUUID()
                )
                every { mockAuth.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth)

                val caseDto = CaseDto(
                    patientFirstName = "John",
                    patientLastName = "Doe",
                    caseName = "Test Case"
                )
                val case = caseService.create(caseDto)

                client.toBlocking().exchange(
                    HttpRequest.POST<Any>("/v1/cases/${case.code}/sync", ""),
                    LockStateDto::class.java
                )

                val request = HttpRequest.DELETE<Any>("/v1/cases/${case.code}/sync")
                val response = client.toBlocking().exchange(request, LockStateDto::class.java)

                response.status() shouldBe HttpStatus.NO_CONTENT
            }

            it("[403] fails to stop sync started by another user") {

                val user1Uid = UUID.randomUUID()
                val user2Uid = UUID.randomUUID()

                val mockAuth1 = mockkClass(Authentication::class)
                every { mockAuth1.attributes } returns mapOf(
                    "userUid" to user1Uid,
                    "accountUid" to UUID.randomUUID()
                )
                every { mockAuth1.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth1)

                val caseDto = CaseDto(
                    patientFirstName = "John",
                    patientLastName = "Doe",
                    caseName = "Test Case"
                )
                val case = caseService.create(caseDto)

                client.toBlocking().exchange(
                    HttpRequest.POST<Any>("/v1/cases/${case.code}/sync", ""),
                    LockStateDto::class.java
                )

                val mockAuth2 = mockkClass(Authentication::class)
                every { mockAuth2.attributes } returns mapOf(
                    "userUid" to user2Uid,
                    "accountUid" to UUID.randomUUID()
                )
                every { mockAuth2.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth2)

                val exception = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.DELETE<Any>("/v1/cases/${case.code}/sync"),
                        LockStateDto::class.java
                    )
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[423] fails to lock a case that is being synced") {

                val user1Uid = UUID.randomUUID()
                val user2Uid = UUID.randomUUID()
                val accountUid = UUID.randomUUID()

                val mockAuth1 = mockkClass(Authentication::class)
                every { mockAuth1.attributes } returns mapOf(
                    "userUid" to user1Uid,
                    "accountUid" to accountUid
                )
                every { mockAuth1.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth1)

                val caseDto = CaseDto(
                    patientFirstName = "John",
                    patientLastName = "Doe",
                    caseName = "Test Case"
                )
                val case = caseService.create(caseDto)

                client.toBlocking().exchange(
                    HttpRequest.POST<Any>("/v1/cases/${case.code}/sync", ""),
                    LockStateDto::class.java
                )

                val mockAuth2 = mockkClass(Authentication::class)
                every { mockAuth2.attributes } returns mapOf(
                    "userUid" to user2Uid,
                    "accountUid" to accountUid
                )
                every { mockAuth2.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth2)

                val exception = shouldThrow<HttpClientResponseException> {
                    val lockRequest = HttpRequest.POST("/v1/cases/${case.code}/lock", "")
                    client.toBlocking().exchange(lockRequest, LockStateDto::class.java)
                }
                exception.status shouldBe HttpStatus.LOCKED
            }

            it("[200] allows root admin to stop sync started by another user") {
                val user1Uid = UUID.randomUUID()
                val mockAuth1 = mockkClass(Authentication::class)
                every { mockAuth1.attributes } returns mapOf(
                    "userUid" to user1Uid,
                    "accountUid" to UUID.randomUUID()
                )
                every { mockAuth1.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth1)

                val caseDto = CaseDto(
                    patientFirstName = "John",
                    patientLastName = "Doe",
                    caseName = "Test Case"
                )
                val case = caseService.create(caseDto)

                client.toBlocking().exchange(
                    HttpRequest.POST<Any>("/v1/cases/${case.code}/sync", ""),
                    LockStateDto::class.java
                )

                val adminUid = UUID.randomUUID()
                val mockAuthAdmin = mockkClass(Authentication::class)
                every { mockAuthAdmin.attributes } returns mapOf(
                    "userUid" to adminUid,
                    "accountUid" to UUID.randomUUID()
                )
                every { mockAuthAdmin.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuthAdmin)

                val request = HttpRequest.DELETE<Any>("/v1/cases/${case.code}/sync")
                val response = client.toBlocking().exchange(request, LockStateDto::class.java)

                response.status() shouldBe HttpStatus.NO_CONTENT
            }

            it("[200] allows account admin to stop sync started by another user in the same account") {
                val accountUid = UUID.randomUUID()
                val user1Uid = UUID.randomUUID()
                val mockAuth1 = mockkClass(Authentication::class)
                every { mockAuth1.attributes } returns mapOf(
                    "userUid" to user1Uid,
                    "accountUid" to accountUid
                )
                every { mockAuth1.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth1)

                val caseDto = CaseDto(
                    patientFirstName = "John",
                    patientLastName = "Doe",
                    caseName = "Test Case"
                )
                val case = caseService.create(caseDto)

                client.toBlocking().exchange(
                    HttpRequest.POST<Any>("/v1/cases/${case.code}/sync", ""),
                    LockStateDto::class.java
                )

                val accountAdminUid = UUID.randomUUID()
                val mockAuthAccountAdmin = mockkClass(Authentication::class)
                every { mockAuthAccountAdmin.attributes } returns mapOf(
                    "userUid" to accountAdminUid,
                    "accountUid" to accountUid
                )
                every { mockAuthAccountAdmin.roles } returns listOf(Permission.CASES_WRITE, Permission.ACCOUNT_ADMIN)
                every { securityService.authentication } returns Optional.of(mockAuthAccountAdmin)

                val request = HttpRequest.DELETE<Any>("/v1/cases/${case.code}/sync")
                val response = client.toBlocking().exchange(request, LockStateDto::class.java)

                response.status() shouldBe HttpStatus.NO_CONTENT
            }
        }

        describe("GET /v1/cases/syncing") {
            it("[200] lists only the cases the current user is syncing") {
                val accountUid = UUID.randomUUID()
                val userUid = UUID.randomUUID()
                authenticateAs(userUid, accountUid)
                val first = createSyncingCase()
                val second = createSyncingCase()
                val stopped = createSyncingCase()
                client.toBlocking().exchange(HttpRequest.DELETE<Any>("/v1/cases/${stopped.code}/sync"), Any::class.java)
                val deleted = createSyncingCase()
                caseRepository.markDeleted(deleted.id, OffsetDateTime.now())
                caseService.create(CaseDto(patientFirstName = "John", patientLastName = "Doe", caseName = "Idle Case"))

                authenticateAs(UUID.randomUUID(), accountUid)
                createSyncingCase()

                authenticateAs(userUid, accountUid)
                val items = findSyncingCases().items

                items.map { it.code } shouldBe listOf(first.code, second.code)
                items.all { it.syncStartedAt != null } shouldBe true
            }

            it("[200] returns an empty list when the user syncs nothing") {
                authenticateAs(UUID.randomUUID(), UUID.randomUUID())

                findSyncingCases().items shouldBe emptyList()
            }

            it("[403] rejects a token restricted to a case") {
                authenticateAs(UUID.randomUUID(), UUID.randomUUID(), mapOf(RESTRICTED_CASE_CODE_ATTR to "ANY"))

                shouldThrow<HttpClientResponseException> {
                    findSyncingCases()
                }.status shouldBe HttpStatus.FORBIDDEN
            }
        }
    }

    private fun authenticateAs(userUid: UUID, accountUid: UUID, restrictions: Map<String, Any> = emptyMap()) {
        val auth = mockkClass(Authentication::class)
        every { auth.attributes } returns mapOf("userUid" to userUid, "accountUid" to accountUid) + restrictions
        every { auth.roles } returns listOf(Permission.CASES_READ, Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
        every { securityService.authentication } returns Optional.of(auth)
    }

    private suspend fun createSyncingCase(): Case {
        val case = caseService.create(CaseDto(patientFirstName = "John", patientLastName = "Doe", caseName = "Syncing Case"))
        client.toBlocking().exchange(HttpRequest.POST<Any>("/v1/cases/${case.code}/sync", ""), LockStateDto::class.java)
        return case
    }

    private fun findSyncingCases(): SyncingCasesResponse =
        client.toBlocking().retrieve(HttpRequest.GET<Any>("/v1/cases/syncing"), SyncingCasesResponse::class.java)
}
