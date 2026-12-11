package io.smileinspector.cms.controller

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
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
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseApprovalStatusDto
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.CaseStatusDto
import io.smileinspector.cms.dto.CaseResponse
import io.smileinspector.cms.service.CaseService
import java.util.Optional
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseStatusControllerTest(
    @Client("/") private val client: HttpClient,
    val caseService: CaseService,
    val securityService: SecurityService,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()

        init {
            postgres.start()
        }
    }

    init {
        register(postgres.instance.perProject())

        describe("PUT /v1/cases/{code}/status") {
            it("[200] updates case status successfully") {
                // given
                val mockAuth = mockkClass(Authentication::class)
                every { mockAuth.attributes } returns mapOf(
                    "userUid" to UUID.randomUUID(),
                    "accountUid" to UUID.randomUUID(),
                    "accountName" to "Test Account",
                )
                every { mockAuth.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth)

                val caseDto = CaseDto(
                    patientFirstName = "John",
                    patientLastName = "Doe",
                    caseName = "Test Case"
                )
                val createdCase = caseService.create(caseDto)
                val statusDto = CaseStatusDto(status = "In Progress")

                // when
                val request = HttpRequest.PUT("/v1/cases/${createdCase.code}/status", statusDto)
                val response = client.toBlocking().exchange(request, CaseResponse::class.java)

                // then
                response.status() shouldBe HttpStatus.OK
                response.body() shouldNotBe null
                response.body()!!.status shouldBe "In Progress"
            }

            it("[400] fails with status longer than 64 characters") {
                // given
                val mockAuth = mockkClass(Authentication::class)
                every { mockAuth.attributes } returns mapOf(
                    "userUid" to UUID.randomUUID(),
                    "accountUid" to UUID.randomUUID()
                )
                every { mockAuth.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth)

                val caseDto = CaseDto(
                    patientFirstName = "John",
                    patientLastName = "Doe",
                    caseName = "Test Case"
                )
                val createdCase = caseService.create(caseDto)
                val longStatus = "A".repeat(65)
                val statusDto = CaseStatusDto(status = longStatus)

                // when & then
                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.PUT("/v1/cases/${createdCase.code}/status", statusDto)
                    client.toBlocking().exchange(request, CaseResponse::class.java)
                }.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[404] fails when case not found") {
                // given
                val mockAuth = mockkClass(Authentication::class)
                every { mockAuth.attributes } returns mapOf(
                    "userUid" to UUID.randomUUID(),
                    "accountUid" to UUID.randomUUID()
                )
                every { mockAuth.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth)

                val statusDto = CaseStatusDto(status = "In Progress")

                // when & then
                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.PUT("/v1/cases/NONEXISTENT/status", statusDto)
                    client.toBlocking().exchange(request, CaseResponse::class.java)
                }.status shouldBe HttpStatus.NOT_FOUND
            }
        }

        describe("PUT /v1/cases/{code}/approval-status") {
            it("[200] updates case approval status successfully") {
                // given
                val mockAuth = mockkClass(Authentication::class)
                every { mockAuth.attributes } returns mapOf(
                    "userUid" to UUID.randomUUID(),
                    "accountUid" to UUID.randomUUID(),
                    "accountName" to "Test Account",
                )
                every { mockAuth.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth)

                val caseDto = CaseDto(
                    patientFirstName = "John",
                    patientLastName = "Doe",
                    caseName = "Test Case"
                )
                val createdCase = caseService.create(caseDto)
                val statusDto = CaseApprovalStatusDto(approvalStatus = "APPROVED")

                // when
                val request = HttpRequest.PUT(
                    "/v1/cases/${createdCase.code}/approval-status", statusDto
                )
                val response = client.toBlocking().exchange(request, CaseResponse::class.java)

                // then
                response.status() shouldBe HttpStatus.OK
                response.body() shouldNotBe null
                response.body()!!.approvalStatus shouldBe "APPROVED"
            }

            it("[400] fails with status longer than 64 characters") {
                // given
                val mockAuth = mockkClass(Authentication::class)
                every { mockAuth.attributes } returns mapOf(
                    "userUid" to UUID.randomUUID(),
                    "accountUid" to UUID.randomUUID()
                )
                every { mockAuth.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth)

                val caseDto = CaseDto(
                    patientFirstName = "John",
                    patientLastName = "Doe",
                    caseName = "Test Case"
                )
                val createdCase = caseService.create(caseDto)
                val longStatus = "A".repeat(65)
                val statusDto = CaseStatusDto(status = longStatus)

                // when & then
                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.PUT(
                        "/v1/cases/${createdCase.code}/approval-status", statusDto
                    )
                    client.toBlocking().exchange(request, CaseResponse::class.java)
                }.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[404] fails when case not found") {
                // given
                val mockAuth = mockkClass(Authentication::class)
                every { mockAuth.attributes } returns mapOf(
                    "userUid" to UUID.randomUUID(),
                    "accountUid" to UUID.randomUUID()
                )
                every { mockAuth.roles } returns listOf(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { securityService.authentication } returns Optional.of(mockAuth)

                val statusDto = CaseApprovalStatusDto(approvalStatus = "APPROVED")

                // when & then
                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.PUT(
                        "/v1/cases/NONEXISTENT/approval-status", statusDto
                    )
                    client.toBlocking().exchange(request, CaseResponse::class.java)
                }.status shouldBe HttpStatus.NOT_FOUND
            }
        }
    }
}
