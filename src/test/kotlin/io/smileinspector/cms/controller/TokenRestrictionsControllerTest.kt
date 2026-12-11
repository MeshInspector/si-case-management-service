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
import io.smileinspector.cms.config.CaseTableCleaner
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.CaseFileResponse
import io.smileinspector.cms.dto.FilePathsRequestDto
import io.smileinspector.cms.dto.PresignedUrlResponseDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.service.CaseService
import io.smileinspector.cms.service.RESTRICTED_CASE_CODE_ATTR
import io.smileinspector.cms.service.RESTRICTED_FILE_PATHS_ATTR
import java.util.Optional
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class TokenRestrictionsControllerTest(
    @Client("/") private val client: HttpClient,
    private val caseTableCleaner: CaseTableCleaner,
    private val caseService: CaseService,
    private val securityService: SecurityService,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()
        private val TEST_USER_UID = UUID.fromString("00000000-0000-0000-0000-000000000001")
        private val TEST_ACCOUNT_UID = UUID.fromString("00000000-0000-0000-0000-000000000002")

        init {
            postgres.start()
        }
    }

    private lateinit var defaultAuthentication: Optional<Authentication>

    private fun authenticateAs(restrictions: Map<String, Any>) {
        val auth = mockkClass(Authentication::class)
        every { auth.name } returns "restricted-token"
        every { auth.roles } returns listOf(Permission.VIEW_ALL_ACCOUNT_CASES, Permission.CASES_READ, Permission.CASES_WRITE)
        every { auth.attributes } returns mapOf(
            "userUid" to TEST_USER_UID,
            "accountUid" to TEST_ACCOUNT_UID,
            "accountName" to "Test Account",
        ) + restrictions
        every { securityService.authentication } returns Optional.of(auth)
    }

    private suspend fun createCase(name: String): Case = caseService.create(
        CaseDto(
            doctorFirstName = "Dr",
            doctorLastName = "Smith",
            patientFirstName = "John",
            patientLastName = "Doe",
            externalId = name,
            caseName = name,
        )
    )

    private fun uploadFiles(caseCode: String, vararg paths: String): List<PresignedUrlResponseDto> =
        client.toBlocking().exchange(
            HttpRequest.POST("/v1/cases/$caseCode/uploads/presigned-urls", FilePathsRequestDto(filePaths = paths.toSet())),
            Argument.listOf(PresignedUrlResponseDto::class.java)
        ).body()!!

    private fun statusOf(request: HttpRequest<*>): HttpStatus =
        try {
            client.toBlocking().exchange(request, String::class.java).status
        } catch (e: HttpClientResponseException) {
            e.status
        }

    init {
        register(postgres.instance.perProject())

        beforeSpec {
            defaultAuthentication = securityService.authentication
        }

        beforeTest {
            caseTableCleaner.deleteAllCasesIncludingDeleted()
        }

        afterTest {
            every { securityService.authentication } returns defaultAuthentication
        }

        describe("token restricted to a case") {
            it("allows the granted case and rejects any other case") {
                val granted = createCase("Granted")
                val other = createCase("Other")
                authenticateAs(mapOf(RESTRICTED_CASE_CODE_ATTR to granted.code))

                statusOf(HttpRequest.GET<Any>("/v1/cases/${granted.code}")) shouldBe HttpStatus.OK
                statusOf(HttpRequest.GET<Any>("/v1/cases/${other.code}")) shouldBe HttpStatus.FORBIDDEN
                statusOf(HttpRequest.GET<Any>("/v1/cases/${other.code}/files")) shouldBe HttpStatus.FORBIDDEN
                statusOf(
                    HttpRequest.POST("/v1/cases/${other.code}/uploads/presigned-urls", FilePathsRequestDto(setOf("a.stl")))
                ) shouldBe HttpStatus.FORBIDDEN
            }

            it("rejects case scoped endpoints of other controllers for another case") {
                val granted = createCase("Granted")
                val other = createCase("Other")
                authenticateAs(mapOf(RESTRICTED_CASE_CODE_ATTR to granted.code))

                listOf(
                    "/v1/cases/{code}/comments",
                    "/v1/cases/{code}/comments/${UUID.randomUUID()}/tags",
                    "/v1/cases/{code}/history",
                    "/v1/cases/{code}/revisions",
                    "/v1/cases/{code}/revisions/patient-shares",
                    "/v1/cases/{code}/application-links",
                    "/v1/cases/{code}/folders",
                ).forEach { path ->
                    statusOf(HttpRequest.GET<Any>(path.replace("{code}", other.code))) shouldBe HttpStatus.FORBIDDEN
                }
                statusOf(
                    HttpRequest.POST("/v1/cases/export", mapOf("caseCode" to other.code, "caseTypes" to listOf("TREATMENT")))
                ) shouldBe HttpStatus.FORBIDDEN

                statusOf(HttpRequest.GET<Any>("/v1/cases/${granted.code}/comments")) shouldBe HttpStatus.OK
                statusOf(HttpRequest.GET<Any>("/v1/cases/${granted.code}/history")) shouldBe HttpStatus.OK
                statusOf(HttpRequest.GET<Any>("/v1/cases/${granted.code}/folders")) shouldBe HttpStatus.OK
            }

            it("rejects listing and creating cases") {
                val granted = createCase("Granted")
                authenticateAs(mapOf(RESTRICTED_CASE_CODE_ATTR to granted.code))

                statusOf(HttpRequest.GET<Any>("/v1/cases")) shouldBe HttpStatus.FORBIDDEN
                statusOf(
                    HttpRequest.POST("/v1/cases", CaseDto(patientFirstName = "Jane", patientLastName = "Doe", caseName = "New"))
                ) shouldBe HttpStatus.FORBIDDEN
            }
        }

        describe("token restricted to files of a case") {
            it("allows only the granted files") {
                val case = createCase("Files")
                val uploaded = uploadFiles(case.code, "granted.stl", "hidden.stl").associateBy { it.filePath }
                authenticateAs(
                    mapOf(RESTRICTED_CASE_CODE_ATTR to case.code, RESTRICTED_FILE_PATHS_ATTR to listOf("granted.stl"))
                )

                statusOf(
                    HttpRequest.POST("/v1/cases/${case.code}/files/by-file-path", FilePathsRequestDto(setOf("granted.stl")))
                ) shouldBe HttpStatus.OK
                statusOf(
                    HttpRequest.POST("/v1/cases/${case.code}/files/by-file-path", FilePathsRequestDto(setOf("granted.stl", "hidden.stl")))
                ) shouldBe HttpStatus.FORBIDDEN
                statusOf(
                    HttpRequest.POST("/v1/cases/${case.code}/files/download-url", FilePathsRequestDto(setOf("hidden.stl")))
                ) shouldBe HttpStatus.FORBIDDEN
                statusOf(
                    HttpRequest.POST("/v1/cases/${case.code}/uploads/presigned-urls", FilePathsRequestDto(setOf("new.stl")))
                ) shouldBe HttpStatus.FORBIDDEN

                val grantedFile = client.toBlocking().retrieve(
                    HttpRequest.GET<Any>("/v1/cases/${case.code}/files/${uploaded.getValue("granted.stl").uid}"),
                    CaseFileResponse::class.java
                )
                grantedFile.key shouldBe "granted.stl"
                statusOf(HttpRequest.GET<Any>("/v1/cases/${case.code}/files/${uploaded.getValue("hidden.stl").uid}")) shouldBe HttpStatus.FORBIDDEN
                statusOf(HttpRequest.DELETE<Any>("/v1/cases/${case.code}/files/${uploaded.getValue("hidden.stl").uid}")) shouldBe HttpStatus.FORBIDDEN
            }

            it("rejects folder operations") {
                val case = createCase("Files")
                authenticateAs(
                    mapOf(RESTRICTED_CASE_CODE_ATTR to case.code, RESTRICTED_FILE_PATHS_ATTR to listOf("granted.stl"))
                )

                statusOf(HttpRequest.GET<Any>("/v1/cases/${case.code}/folders")) shouldBe HttpStatus.FORBIDDEN
                statusOf(HttpRequest.POST("/v1/cases/${case.code}/folders/download-zip", mapOf("path" to ""))) shouldBe HttpStatus.FORBIDDEN
            }

            it("rejects reading the application links with the patient share refs") {
                val case = createCase("Files")
                authenticateAs(
                    mapOf(RESTRICTED_CASE_CODE_ATTR to case.code, RESTRICTED_FILE_PATHS_ATTR to listOf("granted.stl"))
                )

                statusOf(HttpRequest.GET<Any>("/v1/cases/${case.code}/application-links")) shouldBe HttpStatus.FORBIDDEN
            }

            it("rejects listing all files of the case") {
                val case = createCase("Files")
                authenticateAs(
                    mapOf(RESTRICTED_CASE_CODE_ATTR to case.code, RESTRICTED_FILE_PATHS_ATTR to listOf("granted.stl"))
                )

                statusOf(HttpRequest.GET<Any>("/v1/cases/${case.code}/files")) shouldBe HttpStatus.FORBIDDEN
                statusOf(HttpRequest.POST("/v1/cases/${case.code}/files/download-zip/all", "")) shouldBe HttpStatus.FORBIDDEN
            }
        }

        describe("token without restrictions") {
            it("keeps the permission and account based access") {
                val first = createCase("First")
                val second = createCase("Second")
                uploadFiles(first.code, "any.stl")
                authenticateAs(emptyMap())

                statusOf(HttpRequest.GET<Any>("/v1/cases/${first.code}")) shouldBe HttpStatus.OK
                statusOf(HttpRequest.GET<Any>("/v1/cases/${second.code}")) shouldBe HttpStatus.OK
                statusOf(HttpRequest.GET<Any>("/v1/cases")) shouldBe HttpStatus.OK
                statusOf(HttpRequest.GET<Any>("/v1/cases/${first.code}/files")) shouldBe HttpStatus.OK
            }
        }
    }
}
