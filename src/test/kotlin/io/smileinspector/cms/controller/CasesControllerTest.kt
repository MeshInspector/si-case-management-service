package io.smileinspector.cms.controller

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.ints.shouldBeExactly
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldHaveMinLength
import io.kotest.property.Arb
import io.kotest.property.Exhaustive
import io.kotest.property.arbitrary.next
import io.kotest.property.arbitrary.stringPattern
import io.kotest.property.arbs.movies.harryPotterCharacter
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.collection
import io.micronaut.context.env.Environment
import io.micronaut.data.model.Pageable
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
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.config.CaseTableCleaner
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.CaseLinkDto
import io.smileinspector.cms.dto.CaseLinkRelation
import io.smileinspector.cms.dto.LockStateDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseEventType
import io.smileinspector.cms.entity.CaseLink
import io.smileinspector.cms.entity.CaseLinkType
import io.smileinspector.cms.client.BillingApiClient
import io.smileinspector.cms.client.dto.PerformOperationResponseDto
import io.smileinspector.cms.dto.CaseExportResetResponseDto
import io.smileinspector.cms.dto.CaseExportResponseDto
import io.smileinspector.cms.dto.PaginatedCasesListResponse
import io.smileinspector.cms.dto.CaseResponse
import io.smileinspector.cms.mock.MockBillingApiClient
import io.smileinspector.cms.repository.CaseHistoryRepository
import io.smileinspector.cms.repository.CaseLinkRepository
import io.smileinspector.cms.repository.CaseRepository
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import java.util.*
import kotlin.math.max
import kotlin.random.Random

@Serdeable
private data class CaseTestDto(
    val doctorFirstName: String?,
    val doctorLastName: String?,
    val patientFirstName: String,
    val patientLastName: String,
    val externalId: String? = null,
    val description: String? = null,
    val caseName: String,
    val caseType: String? = null,
    val linkedCases: List<CaseLinkDto>? = null,
)

@Serdeable
private data class ExportTestBody(val caseCode: String, val caseTypes: List<String>)

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CasesControllerTest(
    val caseRepository: CaseRepository,
    val caseTableCleaner: CaseTableCleaner,
    val securityService: SecurityService,
    @Client("/") val client: HttpClient,
    val caseHistoryRepository: CaseHistoryRepository,
    val caseLinkRepository: CaseLinkRepository,
    val billingApiClient: BillingApiClient,
) : DescribeSpec() {
    private val billingMock: MockBillingApiClient = billingApiClient as MockBillingApiClient

    companion object {
        private val postgres = PostgresTestContainer()
        private var cases: List<Case> = emptyList()
        private val TEST_USER_UID = UUID.fromString("00000000-0000-0000-0000-000000000001")
        private val TEST_ACCOUNT_UID = UUID.fromString("00000000-0000-0000-0000-000000000002")

        init {
            postgres.start()
        }
    }

    init {
        register(postgres.instance.perProject())

        beforeEach {
            billingMock.reset()
            cases = (1..20).map { index ->
                val date = OffsetDateTime.now().plusMinutes(index.toLong())
                Case(
                    code = "example$index",
                    doctorFirstName = "mr",
                    doctorLastName = "doctor$index",
                    patientFirstName = "mr",
                    patientLastName = "patient$index",
                    externalId = "ref-$index",
                    accountUid = TEST_ACCOUNT_UID,
                    description = "This is a test case number $index",
                    caseName = "Case name $index",
                    caseType = "Retainer",
                    createdAt = date,
                    updatedAt = date,
                )
            }
            caseRepository.saveAll(cases)
        }

        afterEach {
            caseTableCleaner.deleteAllCasesIncludingDeleted()
        }

        describe("GET /v1/cases") {
            it("[200] returns OK from /v1/cases") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)

                response.status() shouldBe HttpStatus.OK
            }

            it("[200] returns 10 existing cases from /v1/cases") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeExactly 10
                responseCases.items[0].code shouldBe "example20"
                responseCases.items[1].code shouldBe "example19"
                responseCases.items[2].code shouldBe "example18"
            }

            it("[200] paginates cases from /v1/cases") {
                val pages = listOf(
                    listOf(0, 5),
                    listOf(1, 5),
                    listOf(2, 5),
                    listOf(3, 5),
                    listOf(0, 10),
                    listOf(1, 10),
                    listOf(0, 15),
                    listOf(1, 15),
                )
                Exhaustive.collection(pages)
                    .checkAll { pageAndSize ->
                        val page = pageAndSize[0]
                        val size = pageAndSize[1]

                        val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?page=$page&size=$size")
                        val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                        val responseCases = response.body()

                        val casesDescCreatedAt = cases.sortedByDescending { it.createdAt }
                        val pageFirstCaseIdx = page * size
                        val pageFirstCase = casesDescCreatedAt[pageFirstCaseIdx]
                        val casesInPage = if (responseCases.items.size == size) size else responseCases.items.size % size
                        var pageLastCaseIdx = max(casesInPage + pageFirstCaseIdx - 1, 0)
                        val pageLastCase = casesDescCreatedAt[pageLastCaseIdx]

                        response.status() shouldBe HttpStatus.OK
                        responseCases.items.size shouldBeExactly casesInPage
                        responseCases.items[0].code shouldBe pageFirstCase.code
                        responseCases.items[responseCases.items.size - 1].code shouldBe pageLastCase.code
                    }
            }

            it("[200] paginates page=0,size=10 cases from /v1/cases") {
                val page = 0
                val size = 10

                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?page=$page&size=$size")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeExactly size
            }

            it("[200] sorts cases by createdAt DESC by default") {
                val oldCaseDate = OffsetDateTime.now().minusDays(1)
                val oldCase = Case(
                    code = "old-case",
                    doctorFirstName = "Dr",
                    doctorLastName = "Old",
                    patientFirstName = "Patient",
                    patientLastName = "Old",
                    accountUid = TEST_ACCOUNT_UID,
                    createdAt = oldCaseDate,
                    updatedAt = oldCaseDate,
                )
                val newCaseDate = OffsetDateTime.now().plusDays(1)
                val newCase = Case(
                    code = "new-case",
                    doctorFirstName = "Dr",
                    doctorLastName = "New",
                    patientFirstName = "Patient",
                    patientLastName = "New",
                    accountUid = TEST_ACCOUNT_UID,
                    createdAt = newCaseDate,
                    updatedAt = newCaseDate,
                )

                caseRepository.saveAll(listOf(oldCase, newCase))

                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeGreaterThan 0

                val firstCase = responseCases.items.first { it.code in listOf("old-case", "new-case") }
                firstCase.code shouldBe "new-case"
            }

            it("[200] respects custom sort parameter") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?sort=code")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeGreaterThan 0

                val sortedCodes = responseCases.items.map { it.code }.sorted()
                responseCases.items.map { it.code } shouldBe sortedCodes
            }

            it("[200] filters cases by searchText in code") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?q=example1")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeGreaterThan 0
                responseCases.items[0].code shouldBe "example19"
            }

            it("[200] test search with q=123") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?q=123")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                // Just check that we get a response, even if no results
                responseCases.items.size shouldBeGreaterThanOrEqual 0
            }

            it("[200] filters cases by searchText in doctor name") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?q=doctor10")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeExactly 1
                responseCases.items[0].doctorLastName shouldBe "doctor10"
            }

            it("[200] filters cases by searchText in patient name") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?q=patient5")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeExactly 1
                responseCases.items[0].patientLastName shouldBe "patient5"
            }

            it("[200] filters cases by searchText in externalId") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?q=ref-10")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeExactly 1
                responseCases.items[0].externalId shouldBe "ref-10"
            }

            it("[200] filters cases by searchText in caseName") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?q=Case%20name%2015")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeExactly 1
                responseCases.items[0].caseName shouldBe "Case name 15"
            }

            it("[200] searchText is case insensitive") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?q=EXAMPLE10")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeExactly 1
                responseCases.items[0].code shouldBe "example10"
            }

            it("[200] searchText with partial match returns multiple results") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?q=example")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.all { it.code.contains("example") } shouldBe true
            }

            it("[200] empty searchText returns all cases") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?q=")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeExactly 10 // default page size
            }

            it("[200] null searchText returns all cases") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeExactly 10 // default page size
            }

            it("[200] filters cases by accountUid") {
                val differentAccountUid = UUID.fromString("10000000-0000-0000-0000-000000000000")
                val foreignCase = Case(
                    code = "foreign-case",
                    doctorFirstName = "Dr",
                    doctorLastName = "Foreign",
                    patientFirstName = "Patient",
                    patientLastName = "Foreign",
                    accountUid = differentAccountUid,
                    caseName = "Foreign Case"
                )
                caseRepository.save(foreignCase)

                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?accountUid=$TEST_ACCOUNT_UID")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                // Verify that foreign case is not returned when filtering by TEST_ACCOUNT_UID
                responseCases.items.any { it.code == "foreign-case" } shouldBe false
                // Verify that only cases from TEST_ACCOUNT_UID are returned
                responseCases.items.size shouldBeExactly 10 // default page size
            }

            it("[200] combines searchText and accountUid filters") {
                val differentAccountUid = UUID.fromString("10000000-0000-0000-0000-000000000000")
                val foreignCase = Case(
                    code = "example-foreign",
                    doctorFirstName = "Dr",
                    doctorLastName = "Foreign",
                    patientFirstName = "Patient",
                    patientLastName = "Foreign",
                    accountUid = differentAccountUid,
                    caseName = "Foreign Case"
                )
                caseRepository.save(foreignCase)

                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?q=example&accountUid=$TEST_ACCOUNT_UID")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.all { it.code.contains("example") } shouldBe true
                responseCases.items.any { it.code == "example-foreign" } shouldBe false
            }

            it("[200] respects sort parameter with searchText") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?q=example&sort=code")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeGreaterThan 0

                val sortedCodes = responseCases.items.map { it.code }.sorted()
                responseCases.items.map { it.code } shouldBe sortedCodes
            }

            it("[200] respects sort parameter with accountUid") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?accountUid=$TEST_ACCOUNT_UID&sort=code")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeGreaterThan 0

                val sortedCodes = responseCases.items.map { it.code }.sorted()
                responseCases.items.map { it.code } shouldBe sortedCodes
            }

            it("[200] filters cases by caseType") {
                val orthodonticCase = Case(
                    code = "ortho-case",
                    doctorFirstName = "Dr",
                    doctorLastName = "Ortho",
                    patientFirstName = "Patient",
                    patientLastName = "Ortho",
                    accountUid = TEST_ACCOUNT_UID,
                    caseName = "Orthodontic Case",
                    caseType = "Orthodontical",
                )
                caseRepository.save(orthodonticCase)

                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?caseType=Orthodontical")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeExactly 1
                responseCases.items[0].code shouldBe "ortho-case"
                responseCases.items[0].caseType shouldBe "Orthodontical"
            }

            it("[200] filters cases by caseName") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?caseName=Case%20name%2015")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeExactly 1
                responseCases.items[0].caseName shouldBe "Case name 15"
            }

            it("[200] filters cases by externalId") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?externalId=ref-10")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeExactly 1
                responseCases.items[0].externalId shouldBe "ref-10"
            }

            describe("created at range") {
                fun createdAtCase(code: String, createdAt: String) = OffsetDateTime.parse(createdAt).let { date ->
                    Case(
                        code = code,
                        doctorFirstName = "Dr",
                        doctorLastName = "Created",
                        patientFirstName = "Patient",
                        patientLastName = "Created",
                        accountUid = TEST_ACCOUNT_UID,
                        caseName = "created-range",
                        createdAt = date,
                        updatedAt = date,
                    )
                }

                fun listCodes(query: String): List<String> =
                    client.toBlocking()
                        .retrieve(
                            HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?caseName=created-range&sort=code&$query"),
                            PaginatedCasesListResponse::class.java,
                        )
                        .items.map { it.code }

                beforeEach {
                    caseRepository.saveAll(
                        listOf(
                            createdAtCase("created-jan-10", "2020-01-10T12:00:00Z"),
                            createdAtCase("created-jan-20", "2020-01-20T12:00:00Z"),
                            createdAtCase("created-jan-30", "2020-01-30T12:00:00Z"),
                        )
                    )
                }

                it("[200] filters cases created at or after createdFrom") {
                    listCodes("createdFrom=2020-01-20T12:00:00Z") shouldBe listOf("created-jan-20", "created-jan-30")
                }

                it("[200] filters cases created at or before createdTo") {
                    listCodes("createdTo=2020-01-20T12:00:00Z") shouldBe listOf("created-jan-10", "created-jan-20")
                }

                it("[200] filters cases created within createdFrom and createdTo") {
                    listCodes("createdFrom=2020-01-15T00:00:00Z&createdTo=2020-01-25T00:00:00Z") shouldBe listOf("created-jan-20")
                }

                it("[200] accepts a non-UTC offset") {
                    listCodes("createdFrom=2020-01-20T15:00:00%2B03:00&createdTo=2020-01-20T15:00:00%2B03:00") shouldBe listOf("created-jan-20")
                }

                it("[400] rejects a malformed date") {
                    val exception = shouldThrow<HttpClientResponseException> {
                        client.toBlocking().exchange(HttpRequest.GET<Any>("/v1/cases?createdFrom=yesterday"), String::class.java)
                    }
                    exception.status shouldBe HttpStatus.BAD_REQUEST
                }
            }

            it("[200] respects sort parameter with all filters") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?q=example&accountUid=$TEST_ACCOUNT_UID&sort=code")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeGreaterThan 0

                val sortedCodes = responseCases.items.map { it.code }.sorted()
                responseCases.items.map { it.code } shouldBe sortedCodes
            }

            it("[200] uses default sort (updatedAt DESC) when sort parameter is null") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeGreaterThan 1

                // Check that cases are sorted by updatedAt DESC (newest first)
                for (i in 0 until responseCases.items.size - 1) {
                    val currentUpdatedAt = responseCases.items[i].updatedAt
                    val nextUpdatedAt = responseCases.items[i + 1].updatedAt
                    currentUpdatedAt.isAfter(nextUpdatedAt) || currentUpdatedAt.isEqual(nextUpdatedAt) shouldBe true
                }
            }

            it("[200] uses default sort (updatedAt DESC) when sort parameter is empty") {
                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?sort=")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBeGreaterThan 1

                // Check that cases are sorted by updatedAt DESC (newest first)
                for (i in 0 until responseCases.items.size - 1) {
                    val currentUpdatedAt = responseCases.items[i].updatedAt
                    val nextUpdatedAt = responseCases.items[i + 1].updatedAt
                    currentUpdatedAt.isAfter(nextUpdatedAt) || currentUpdatedAt.isEqual(nextUpdatedAt) shouldBe true
                }
            }

            it("[200] get cases by accountUid") {
                val accountUid = "00000000-0000-0000-0000-000000000111"
                val foreignCase = Case(
                    code = "example111",
                    doctorFirstName = "Dr",
                    doctorLastName = "Foreign",
                    patientFirstName = "Patient",
                    patientLastName = "Foreign",
                    accountUid = UUID.fromString(accountUid),
                    caseName = "Case111"
                )
                caseRepository.save(foreignCase)

                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "admin-user"
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                val request = HttpRequest.GET<PaginatedCasesListResponse>(
                    "/v1/cases?page=0&size=10&accountUids=$accountUid"
                )
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBe 1
                responseCases.items[0].code shouldBe "example111"
            }

            it("[200] get cases by selected accountUids (Root only)") {
                val fakeAccountUid = "00000000-0000-0000-0000-00000000777"
                val accountUid = "00000000-0000-0000-0000-000000000111"
                val foreignCase = Case(
                    code = "example111",
                    doctorFirstName = "Dr",
                    doctorLastName = "Foreign",
                    patientFirstName = "Patient",
                    patientLastName = "Foreign",
                    accountUid = UUID.fromString(accountUid),
                    caseName = "Case111"
                )
                caseRepository.save(foreignCase)

                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "admin-user"
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                val request = HttpRequest.GET<PaginatedCasesListResponse>(
                    "/v1/cases?page=0&size=10&accountUids=$accountUid,$fakeAccountUid"
                )
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.items.size shouldBe 1
                responseCases.items[0].code shouldBe "example111"
            }

            it("[200] enriches every case in the page with its linked cases from both directions") {
                val parent = caseRepository.save(
                    Case(
                        code = "refine-parent",
                        doctorFirstName = "Dr",
                        doctorLastName = "Parent",
                        patientFirstName = "Pat",
                        patientLastName = "Parent",
                        accountUid = TEST_ACCOUNT_UID,
                        caseName = "Parent Case",
                    )
                )
                listOf("refine-child-a", "refine-child-b").forEach { code ->
                    val child = caseRepository.save(
                        Case(
                            code = code,
                            doctorFirstName = "Dr",
                            doctorLastName = "Parent",
                            patientFirstName = "Pat",
                            patientLastName = "Parent",
                            accountUid = TEST_ACCOUNT_UID,
                            caseName = "Parent Case",
                        )
                    )
                    caseLinkRepository.save(
                        CaseLink.of(child.id, parent.id, CaseLinkRelation.REFINED_CASE)
                    )
                }

                val request = HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?q=refine&size=50")
                val response = client.toBlocking().exchange(request, PaginatedCasesListResponse::class.java)
                val items = response.body().items

                val parentItem = items.first { it.code == "refine-parent" }
                parentItem.linkedCases.map { it.linkType to it.caseCode }.toSet() shouldBe setOf(
                    CaseLinkRelation.REFINEMENT to "refine-child-a",
                    CaseLinkRelation.REFINEMENT to "refine-child-b",
                )

                val childItem = items.first { it.code == "refine-child-a" }
                childItem.linkedCases.map { it.linkType to it.caseCode } shouldBe listOf(
                    CaseLinkRelation.REFINED_CASE to "refine-parent"
                )
            }
        }

        describe("GET /v1/cases/{code}") {
            it("[200] returns 2nd created case from /v1/cases/{code}") {
                val request = HttpRequest.GET<CaseResponse>("/v1/cases/example2")
                val response = client.toBlocking().exchange(request, CaseResponse::class.java)
                val responseCases = response.body()

                response.status() shouldBe HttpStatus.OK
                responseCases.code shouldBe "example2"
                responseCases.doctorFirstName shouldBe "mr"
                responseCases.doctorLastName shouldBe "doctor2"
                responseCases.patientFirstName shouldBe "mr"
                responseCases.patientLastName shouldBe "patient2"
                responseCases.description shouldBe "This is a test case number 2"
                responseCases.caseName shouldBe "Case name 2"
                responseCases.caseType shouldBe "Retainer"
                responseCases.linkedCases shouldBe emptyList()
            }

            it("[200] returns the linked cases of a single case from both directions") {
                val parent = caseRepository.save(
                    Case(
                        code = "single-parent",
                        patientFirstName = "Pat",
                        patientLastName = "Parent",
                        accountUid = TEST_ACCOUNT_UID,
                        caseName = "Parent Case",
                    )
                )
                val refinement = caseRepository.save(
                    Case(
                        code = "single-ref",
                        patientFirstName = "Pat",
                        patientLastName = "Parent",
                        accountUid = TEST_ACCOUNT_UID,
                        caseName = "Parent Case",
                    )
                )
                val link = caseLinkRepository
                    .save(CaseLink.of(refinement.id, parent.id, CaseLinkRelation.REFINED_CASE))

                val parentResponse = client.toBlocking()
                    .exchange(HttpRequest.GET<CaseResponse>("/v1/cases/single-parent"), CaseResponse::class.java)
                val parentLink = parentResponse.body().linkedCases.single()
                parentLink.linkType shouldBe CaseLinkRelation.REFINEMENT
                parentLink.caseCode shouldBe "single-ref"
                parentLink.createdAt?.toInstant()?.truncatedTo(ChronoUnit.MILLIS) shouldBe
                    link.createdAt.toInstant().truncatedTo(ChronoUnit.MILLIS)

                val refinementResponse = client.toBlocking()
                    .exchange(HttpRequest.GET<CaseResponse>("/v1/cases/single-ref"), CaseResponse::class.java)
                val refinementLink = refinementResponse.body().linkedCases.single()
                refinementLink.linkType shouldBe CaseLinkRelation.REFINED_CASE
                refinementLink.caseCode shouldBe "single-parent"
                refinementLink.createdAt?.toInstant()?.truncatedTo(ChronoUnit.MILLIS) shouldBe
                    link.createdAt.toInstant().truncatedTo(ChronoUnit.MILLIS)
            }

            it("[200] returns the link creation time, not the linked case creation time") {
                val parent = caseRepository.save(
                    Case(
                        code = "link-time-parent",
                        patientFirstName = "Pat",
                        patientLastName = "Parent",
                        accountUid = TEST_ACCOUNT_UID,
                        caseName = "Parent Case",
                        createdAt = OffsetDateTime.now().minusDays(10),
                    )
                )
                val refinement = caseRepository.save(
                    Case(
                        code = "link-time-ref",
                        patientFirstName = "Pat",
                        patientLastName = "Parent",
                        accountUid = TEST_ACCOUNT_UID,
                        caseName = "Parent Case",
                        createdAt = OffsetDateTime.now().minusDays(5),
                    )
                )
                val linkCreatedAt = OffsetDateTime.now().minusDays(1)
                caseLinkRepository.save(
                    CaseLink.of(refinement.id, parent.id, CaseLinkRelation.REFINED_CASE).copy(createdAt = linkCreatedAt)
                )

                val response = client.toBlocking()
                    .exchange(HttpRequest.GET<CaseResponse>("/v1/cases/link-time-ref"), CaseResponse::class.java)

                val linkedCase = response.body().linkedCases.single()
                linkedCase.caseCode shouldBe parent.code
                linkedCase.createdAt?.toInstant()?.truncatedTo(ChronoUnit.MILLIS) shouldBe
                    linkCreatedAt.toInstant().truncatedTo(ChronoUnit.MILLIS)
                linkedCase.createdAt?.toInstant()?.truncatedTo(ChronoUnit.DAYS) shouldNotBe
                    parent.createdAt.toInstant().truncatedTo(ChronoUnit.DAYS)
            }

            it("[200] returns the linked cases sorted by link creation time, newest first") {
                val parent = caseRepository.save(
                    Case(
                        code = "sorted-parent",
                        patientFirstName = "Pat",
                        patientLastName = "Parent",
                        accountUid = TEST_ACCOUNT_UID,
                        caseName = "Parent Case",
                    )
                )
                listOf("sorted-oldest" to 30L, "sorted-newest" to 1L, "sorted-middle" to 10L).forEach { (code, daysAgo) ->
                    val refinement = caseRepository.save(
                        Case(
                            code = code,
                            patientFirstName = "Pat",
                            patientLastName = "Parent",
                            accountUid = TEST_ACCOUNT_UID,
                            caseName = "Parent Case",
                        )
                    )
                    caseLinkRepository.save(
                        CaseLink.of(refinement.id, parent.id, CaseLinkRelation.REFINED_CASE)
                            .copy(createdAt = OffsetDateTime.now().minusDays(daysAgo))
                    )
                }

                val response = client.toBlocking()
                    .exchange(HttpRequest.GET<CaseResponse>("/v1/cases/sorted-parent"), CaseResponse::class.java)

                response.body().linkedCases.map { it.caseCode } shouldBe listOf(
                    "sorted-newest",
                    "sorted-middle",
                    "sorted-oldest",
                )
            }

            it("[404] returns NOT_FOUND from GET /v1/cases/{code}") {
                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.GET<CaseResponse>("/v1/cases/non-existing-example")
                    val response = client.toBlocking().exchange(request, CaseResponse::class.java)

                    response.status() shouldBe HttpStatus.NOT_FOUND
                }
            }
        }

        describe("POST /v1/cases") {
            it("[201] creates a case") {
                val dtos = listOf(
                    CaseTestDto(
                        Arb.harryPotterCharacter().toString(),
                        Arb.harryPotterCharacter().toString(),
                        Arb.harryPotterCharacter().toString(),
                        Arb.harryPotterCharacter().toString(),
                        Arb.stringPattern(pattern = "\\W{4}-\\d{6}").next(),
                        caseName = Arb.stringPattern(pattern = ".{5,30}").next(),
                        caseType = "Orthodontical",
                    ),
                    CaseTestDto(
                        Arb.harryPotterCharacter().toString(),
                        Arb.harryPotterCharacter().toString(),
                        Arb.harryPotterCharacter().toString(),
                        Arb.harryPotterCharacter().toString(),
                        caseName = Arb.stringPattern(pattern = ".{5,30}").next(),
                        caseType = "Veneer",
                    ),
                    CaseTestDto(
                        Arb.harryPotterCharacter().toString(),
                        Arb.harryPotterCharacter().toString(),
                        Arb.harryPotterCharacter().toString(),
                        Arb.harryPotterCharacter().toString(),
                        externalId = null,
                        caseName = Arb.stringPattern(pattern = ".{5,30}").next(),
                        caseType = null,
                    ),
                )
                Exhaustive.collection(dtos)
                    .checkAll { body ->
                        val request = HttpRequest.POST("/v1/cases", body)
                        val response = client.toBlocking().exchange(request, CaseResponse::class.java)

                        response.status() shouldBe HttpStatus.CREATED
                        response.body().code shouldHaveMinLength 10
                        response.body().doctorFirstName shouldBe body.doctorFirstName
                        response.body().doctorLastName shouldBe body.doctorLastName
                        response.body().patientFirstName shouldBe body.patientFirstName
                        response.body().patientLastName shouldBe body.patientLastName
                        response.body().description shouldBe body.description
                        response.body().caseName shouldBe body.caseName
                        response.body().caseType shouldBe (body.caseType ?: "ALIGNER")
                    }
            }

            it("[400] fails create a case with missing required fields") {
                val dtos = listOf(
                    CaseTestDto(
                        doctorFirstName = null,
                        doctorLastName = null,
                        patientFirstName = "",
                        patientLastName = "",
                        caseName = "",
                    ),
                    CaseTestDto(
                        doctorFirstName = null,
                        doctorLastName = null,
                        patientFirstName = "",
                        patientLastName = "ValidLastName",
                        caseName = "ValidCaseName",
                    ),
                    CaseTestDto(
                        doctorFirstName = null,
                        doctorLastName = null,
                        patientFirstName = "ValidFirstName",
                        patientLastName = "",
                        caseName = "ValidCaseName",
                    ),
                    CaseTestDto(
                        doctorFirstName = null,
                        doctorLastName = null,
                        patientFirstName = "ValidFirstName",
                        patientLastName = "ValidLastName",
                        caseName = "",
                    ),
                )
                Exhaustive.collection(dtos)
                    .checkAll { body ->
                        shouldThrow<HttpClientResponseException> {
                            val request = HttpRequest.POST("/v1/cases", body)
                            val response = client.toBlocking().exchange(request, CaseResponse::class.java)

                            response.status() shouldBe HttpStatus.BAD_REQUEST
                        }
                    }
            }

            it("[201] creates a refinement taking patient/case metadata from the original and doctor/externalId/description from the request") {
                val original = caseRepository.save(
                    Case(
                        code = "refine-original",
                        doctorFirstName = "Dr",
                        doctorLastName = "Original",
                        patientFirstName = "Pat",
                        patientLastName = "Original",
                        externalId = "ext-original",
                        description = "Original description",
                        caseName = "Original Case Name",
                        caseType = "Braces",
                        accountUid = TEST_ACCOUNT_UID,
                    )
                )

                val body = CaseTestDto(
                    doctorFirstName = "Refined",
                    doctorLastName = "Doctor",
                    patientFirstName = "IGNORED",
                    patientLastName = "IGNORED",
                    externalId = "ext-refined",
                    description = "Refined description",
                    caseName = "IGNORED",
                    caseType = "IGNORED",
                    linkedCases = listOf(
                        CaseLinkDto(linkType = CaseLinkRelation.REFINED_CASE, caseCode = original.code)
                    ),
                )

                val request = HttpRequest.POST("/v1/cases", body)
                val response = client.toBlocking().exchange(request, CaseResponse::class.java)

                response.status() shouldBe HttpStatus.CREATED
                val created = response.body()
                // Patient and case metadata come from the original
                created.patientFirstName shouldBe "Pat"
                created.patientLastName shouldBe "Original"
                created.caseName shouldBe "Original Case Name"
                created.caseType shouldBe "Braces"
                // Doctor, externalId and description are overridden from the request body
                created.doctorFirstName shouldBe "Refined"
                created.doctorLastName shouldBe "Doctor"
                created.externalId shouldBe "ext-refined"
                created.description shouldBe "Refined description"
                // A brand new unique code is generated, never reused from the original
                created.code shouldNotBe original.code
                created.linkedCases.map { it.linkType to it.caseCode } shouldBe listOf(
                    CaseLinkRelation.REFINED_CASE to original.code
                )
                created.linkedCases.single().createdAt shouldNotBe null

                val dbCase = caseRepository.findOneByCode(created.code).get()
                dbCase.accountUid shouldBe TEST_ACCOUNT_UID
                val link = caseLinkRepository
                    .findByFromCaseIdAndLinkType(dbCase.id, CaseLinkType.REFINEMENT)
                    .single()
                link.toCaseId shouldBe original.id
                link.createdByUserUid shouldBe TEST_USER_UID
            }

            it("[201] creates a case that is the refinement parent of an existing case") {
                val existing = caseRepository.save(
                    Case(
                        code = "reverse-ref",
                        patientFirstName = "Pat",
                        patientLastName = "Reverse",
                        caseName = "Reverse Case",
                        accountUid = TEST_ACCOUNT_UID,
                    )
                )

                val body = CaseTestDto(
                    doctorFirstName = "A",
                    doctorLastName = "B",
                    patientFirstName = "New",
                    patientLastName = "Parent",
                    caseName = "New Parent Case",
                    linkedCases = listOf(
                        CaseLinkDto(linkType = CaseLinkRelation.REFINEMENT, caseCode = existing.code)
                    ),
                )

                val response = client.toBlocking().exchange(HttpRequest.POST("/v1/cases", body), CaseResponse::class.java)

                response.status() shouldBe HttpStatus.CREATED
                val created = response.body()
                created.patientFirstName shouldBe "New"
                created.caseName shouldBe "New Parent Case"
                created.linkedCases.map { it.linkType to it.caseCode } shouldBe listOf(
                    CaseLinkRelation.REFINEMENT to existing.code
                )

                val storedLink = caseLinkRepository
                    .findByFromCaseIdAndLinkType(existing.id, CaseLinkType.REFINEMENT)
                    .single()
                storedLink.toCaseId shouldBe caseRepository.findOneByCode(created.code).get().id
            }

            it("[201] creates a case that is the refinement parent of several existing cases") {
                val existing = listOf("multi-ref-a", "multi-ref-b").map { code ->
                    caseRepository.save(
                        Case(
                            code = code,
                            patientFirstName = "Pat",
                            patientLastName = "Multi",
                            caseName = "Multi Case",
                            accountUid = TEST_ACCOUNT_UID,
                        )
                    )
                }

                val body = CaseTestDto(
                    doctorFirstName = "A",
                    doctorLastName = "B",
                    patientFirstName = "New",
                    patientLastName = "Parent",
                    caseName = "New Parent Case",
                    linkedCases = existing.map {
                        CaseLinkDto(linkType = CaseLinkRelation.REFINEMENT, caseCode = it.code)
                    },
                )

                val response = client.toBlocking().exchange(HttpRequest.POST("/v1/cases", body), CaseResponse::class.java)

                response.status() shouldBe HttpStatus.CREATED
                response.body().linkedCases.map { it.linkType to it.caseCode }.toSet() shouldBe setOf(
                    CaseLinkRelation.REFINEMENT to "multi-ref-a",
                    CaseLinkRelation.REFINEMENT to "multi-ref-b",
                )

                val createdId = caseRepository.findOneByCode(response.body().code).get().id
                existing.forEach { linked ->
                    caseLinkRepository
                        .findByFromCaseIdAndLinkType(linked.id, CaseLinkType.REFINEMENT)
                        .single().toCaseId shouldBe createdId
                }
            }

            it("[404] fails to create a case linked to a case that does not exist") {
                val body = CaseTestDto(
                    doctorFirstName = "A",
                    doctorLastName = "B",
                    patientFirstName = "C",
                    patientLastName = "D",
                    caseName = "Case",
                    linkedCases = listOf(
                        CaseLinkDto(linkType = CaseLinkRelation.REFINED_CASE, caseCode = "does-not-exist")
                    ),
                )
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases", body)
                    client.toBlocking().exchange(request, CaseResponse::class.java)
                }
                exception.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[400] fails to create a case with more linked cases than the allowed maximum") {
                val body = CaseTestDto(
                    doctorFirstName = "A",
                    doctorLastName = "B",
                    patientFirstName = "C",
                    patientLastName = "D",
                    caseName = "Case",
                    linkedCases = (1..CaseDto.MAX_LINKED_CASES + 1).map {
                        CaseLinkDto(linkType = CaseLinkRelation.REFINEMENT, caseCode = "over-limit-$it")
                    },
                )
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases", body)
                    client.toBlocking().exchange(request, CaseResponse::class.java)
                }
                exception.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[201] creates a refinement of a case that is itself a refinement") {
                val original = caseRepository.save(
                    Case(
                        code = "chain-original",
                        patientFirstName = "Pat",
                        patientLastName = "Root",
                        caseName = "Root Case",
                        accountUid = TEST_ACCOUNT_UID,
                    )
                )
                val refinement = caseRepository.save(
                    Case(
                        code = "chain-refinement",
                        patientFirstName = "Pat",
                        patientLastName = "Root",
                        caseName = "Root Case",
                        accountUid = TEST_ACCOUNT_UID,
                    )
                )
                caseLinkRepository.save(CaseLink.of(refinement.id, original.id, CaseLinkRelation.REFINED_CASE))

                val body = CaseTestDto(
                    doctorFirstName = "A",
                    doctorLastName = "B",
                    patientFirstName = "C",
                    patientLastName = "D",
                    caseName = "Case",
                    linkedCases = listOf(
                        CaseLinkDto(linkType = CaseLinkRelation.REFINED_CASE, caseCode = refinement.code)
                    ),
                )
                val response = client.toBlocking().exchange(HttpRequest.POST("/v1/cases", body), CaseResponse::class.java)

                response.status() shouldBe HttpStatus.CREATED
                response.body().linkedCases.map { it.linkType to it.caseCode } shouldBe listOf(
                    CaseLinkRelation.REFINED_CASE to refinement.code
                )

                val middleResponse = client.toBlocking()
                    .exchange(HttpRequest.GET<CaseResponse>("/v1/cases/${refinement.code}"), CaseResponse::class.java)
                middleResponse.body().linkedCases.map { it.linkType to it.caseCode }.toSet() shouldBe setOf(
                    CaseLinkRelation.REFINED_CASE to original.code,
                    CaseLinkRelation.REFINEMENT to response.body().code,
                )
            }

            it("[400] fails to create a case with a linked case that already has a refinement parent") {
                val original = caseRepository.save(
                    Case(
                        code = "taken-original",
                        patientFirstName = "Pat",
                        patientLastName = "Root",
                        caseName = "Root Case",
                        accountUid = TEST_ACCOUNT_UID,
                    )
                )
                val refinement = caseRepository.save(
                    Case(
                        code = "taken-refinement",
                        patientFirstName = "Pat",
                        patientLastName = "Root",
                        caseName = "Root Case",
                        accountUid = TEST_ACCOUNT_UID,
                    )
                )
                caseLinkRepository.save(CaseLink.of(refinement.id, original.id, CaseLinkRelation.REFINED_CASE))

                val body = CaseTestDto(
                    doctorFirstName = "A",
                    doctorLastName = "B",
                    patientFirstName = "C",
                    patientLastName = "D",
                    caseName = "Case",
                    linkedCases = listOf(
                        CaseLinkDto(linkType = CaseLinkRelation.REFINEMENT, caseCode = refinement.code)
                    ),
                )
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases", body)
                    client.toBlocking().exchange(request, CaseResponse::class.java)
                }
                exception.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[400] fails to create a case that would refine more than one other case") {
                val firstParent = caseRepository.save(
                    Case(
                        code = "multi-parent-a",
                        patientFirstName = "Pat",
                        patientLastName = "Root",
                        caseName = "Root Case",
                        accountUid = TEST_ACCOUNT_UID,
                    )
                )
                val secondParent = caseRepository.save(
                    Case(
                        code = "multi-parent-b",
                        patientFirstName = "Pat",
                        patientLastName = "Root",
                        caseName = "Root Case",
                        accountUid = TEST_ACCOUNT_UID,
                    )
                )

                val body = CaseTestDto(
                    doctorFirstName = "A",
                    doctorLastName = "B",
                    patientFirstName = "C",
                    patientLastName = "D",
                    caseName = "Case",
                    linkedCases = listOf(
                        CaseLinkDto(linkType = CaseLinkRelation.REFINED_CASE, caseCode = firstParent.code),
                        CaseLinkDto(linkType = CaseLinkRelation.REFINED_CASE, caseCode = secondParent.code),
                    ),
                )
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases", body)
                    client.toBlocking().exchange(request, CaseResponse::class.java)
                }
                exception.status shouldBe HttpStatus.BAD_REQUEST
            }
        }

        describe("PUT /v1/cases/{code}") {
            it("[200] updates a case") {
                val dtos = listOf(
                    CaseTestDto(
                        doctorFirstName = Arb.harryPotterCharacter().toString(),
                        doctorLastName = Arb.harryPotterCharacter().toString(),
                        patientFirstName = Arb.harryPotterCharacter().toString(),
                        patientLastName = Arb.harryPotterCharacter().toString(),
                        description = Arb.stringPattern(pattern = ".{10,100}").next(),
                        caseName = Arb.stringPattern(pattern = ".{5,30}").next(),
                        externalId = Arb.stringPattern(pattern = "\\W{6}-\\d{6}").next(),
                        caseType = "Braces",
                    ),
                    CaseTestDto(
                        doctorFirstName = Arb.harryPotterCharacter().toString(),
                        doctorLastName = Arb.harryPotterCharacter().toString(),
                        patientFirstName = Arb.harryPotterCharacter().toString(),
                        patientLastName = Arb.harryPotterCharacter().toString(),
                        description = Arb.stringPattern(pattern = ".{10,100}").next(),
                        caseName = Arb.stringPattern(pattern = ".{5,30}").next(),
                        caseType = "Nightguards",
                    ),
                    CaseTestDto(
                        doctorFirstName = Arb.harryPotterCharacter().toString(),
                        doctorLastName = Arb.harryPotterCharacter().toString(),
                        patientFirstName = Arb.harryPotterCharacter().toString(),
                        patientLastName = Arb.harryPotterCharacter().toString(),
                        description = Arb.stringPattern(pattern = ".{10,100}").next(),
                        caseName = Arb.stringPattern(pattern = ".{5,30}").next(),
                        externalId = null,
                        caseType = null,
                    ),
                )
                val caseIdx = Random.nextInt(0, cases.size - 1)
                val case = cases[caseIdx]
                Exhaustive.collection(dtos)
                    .checkAll { body ->
                        var dbCase = caseRepository.findOneByCode(case.code).get()
                        body.doctorFirstName shouldNotBe dbCase.doctorFirstName
                        body.doctorLastName shouldNotBe dbCase.doctorLastName
                        body.patientFirstName shouldNotBe dbCase.patientFirstName
                        body.patientLastName shouldNotBe dbCase.patientLastName
                        body.description shouldNotBe dbCase.description
                        body.caseName shouldNotBe dbCase.caseName
                        body.externalId == dbCase.externalId shouldNotBe true

                        val request = HttpRequest.PUT("/v1/cases/${case.code}", body)
                        val response = client.toBlocking().exchange(request, CaseResponse::class.java)
                        val responseCase = response.body()
                        dbCase = caseRepository.findOneByCode(case.code).get()

                        response.status() shouldBe HttpStatus.OK
                        responseCase.code shouldBe case.code
                        responseCase.doctorFirstName shouldBe dbCase.doctorFirstName
                        responseCase.doctorFirstName shouldNotBe null
                        responseCase.doctorFirstName shouldNotBe ""
                        responseCase.doctorLastName shouldBe dbCase.doctorLastName
                        responseCase.doctorLastName shouldNotBe null
                        responseCase.doctorLastName shouldNotBe ""
                        responseCase.patientFirstName shouldBe dbCase.patientFirstName
                        responseCase.patientFirstName shouldNotBe null
                        responseCase.patientFirstName shouldNotBe ""
                        responseCase.patientLastName shouldBe dbCase.patientLastName
                        responseCase.patientLastName shouldNotBe null
                        responseCase.patientLastName shouldNotBe ""
                        responseCase.description shouldBe dbCase.description
                        responseCase.caseName shouldBe dbCase.caseName
                        responseCase.externalId shouldBe dbCase.externalId
                        responseCase.caseType shouldBe dbCase.caseType
                    }
            }

            it("[423] fails to update a locked case by another user") {
                val caseIdx = Random.nextInt(0, cases.size - 1)
                val case = cases[caseIdx]
                val body = CaseTestDto(
                    doctorFirstName = "Updated",
                    doctorLastName = "Doctor",
                    patientFirstName = "Updated",
                    patientLastName = "Patient",
                    caseName = "Updated Case Name"
                )

                // Lock the case by current user
                val lockRequest = HttpRequest.POST("/v1/cases/${case.code}/lock", "")
                client.toBlocking().exchange(lockRequest, LockStateDto::class.java)

                // Try to update the case - should succeed because it's locked by current user
                val updateRequest = HttpRequest.PUT("/v1/cases/${case.code}", body)
                val updateResponse = client.toBlocking().exchange(updateRequest, CaseResponse::class.java)
                updateResponse.status() shouldBe HttpStatus.OK

                // Now unlock the case
                val unlockRequest = HttpRequest.DELETE<Any>("/v1/cases/${case.code}/lock")
                client.toBlocking().exchange(unlockRequest, CaseResponse::class.java)

                // Lock the case by a different user (simulate by changing the lockedByUid in database)
                val dbCase = caseRepository.findOneByCode(case.code).get()
                val differentUserUid = UUID.fromString("00000000-0000-0000-0000-000000000097")
                val lockedCase = dbCase.copy(
                    isLocked = true,
                    lockedByUid = differentUserUid,
                    lockedAt = OffsetDateTime.now()
                )
                caseRepository.update(lockedCase)

                // Try to update the case - should fail because it's locked by another user
                val exception = shouldThrow<HttpClientResponseException> {
                    val secondUpdateRequest = HttpRequest.PUT("/v1/cases/${case.code}", body)
                    client.toBlocking().exchange(secondUpdateRequest, CaseResponse::class.java)
                }
                exception.status shouldBe HttpStatus.LOCKED
            }

            it("[423] admin cannot update case locked by another user") {
                val caseIdx = Random.nextInt(0, cases.size - 1)
                val case = cases[caseIdx]
                val updateBody = CaseTestDto(
                    doctorFirstName = "Admin",
                    doctorLastName = "Update",
                    patientFirstName = "Admin",
                    patientLastName = "Patient",
                    caseName = "Admin Updated Case"
                )

                // Lock the case by a different user (simulate by changing the lockedByUid in database)
                val dbCase = caseRepository.findOneByCode(case.code).get()
                val differentUserUid = UUID.fromString("00000000-0000-0000-0000-000000000098")
                val lockedCase = dbCase.copy(
                    isLocked = true,
                    lockedByUid = differentUserUid,
                    lockedAt = OffsetDateTime.now()
                )
                caseRepository.update(lockedCase)

                // Switch to admin user
                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "admin-user"
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                // Admin should NOT be able to update the locked case (unlock first)
                val exception = shouldThrow<HttpClientResponseException> {
                    val updateRequest = HttpRequest.PUT("/v1/cases/${case.code}", updateBody)
                    client.toBlocking().exchange(updateRequest, CaseResponse::class.java)
                }
                exception.status shouldBe HttpStatus.LOCKED
            }

            it("[204] admin can unlock case locked by another user") {
                val caseIdx = Random.nextInt(0, cases.size - 1)
                val case = cases[caseIdx]

                // Lock the case by a different user (simulate by changing the lockedByUid in database)
                val dbCase = caseRepository.findOneByCode(case.code).get()
                val differentUserUid = UUID.fromString("00000000-0000-0000-0000-000000000096")
                val lockedCase = dbCase.copy(
                    isLocked = true,
                    lockedByUid = differentUserUid,
                    lockedAt = OffsetDateTime.now()
                )
                caseRepository.update(lockedCase)

                // Switch to admin user
                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "admin-user"
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                // Admin should be able to unlock the case locked by another user
                val unlockRequest = HttpRequest.DELETE<Any>("/v1/cases/${case.code}/lock")
                val unlockResponse = client.toBlocking().exchange(unlockRequest, CaseResponse::class.java)
                unlockResponse.status() shouldBe HttpStatus.NO_CONTENT

                // Verify case is unlocked
                val unlockedCase = caseRepository.findOneByCode(case.code).get()
                unlockedCase.isLocked shouldBe false
                unlockedCase.lockedByUid shouldBe null
                unlockedCase.lockedAt shouldBe null
            }

            it("[400] fails update a case with missing required fields") {
                val dtos = listOf(
                    CaseTestDto(
                        doctorFirstName = null,
                        doctorLastName = null,
                        patientFirstName = "",
                        patientLastName = "",
                        caseName = "",
                    ),
                    CaseTestDto(
                        doctorFirstName = null,
                        doctorLastName = null,
                        patientFirstName = "",
                        patientLastName = "ValidLastName",
                        caseName = "ValidCaseName",
                    ),
                    CaseTestDto(
                        doctorFirstName = null,
                        doctorLastName = null,
                        patientFirstName = "ValidFirstName",
                        patientLastName = "",
                        caseName = "ValidCaseName",
                    ),
                    CaseTestDto(
                        doctorFirstName = null,
                        doctorLastName = null,
                        patientFirstName = "ValidFirstName",
                        patientLastName = "ValidLastName",
                        caseName = "",
                    ),
                )
                val caseIdx = Random.nextInt(0, cases.size - 1)
                val case = cases[caseIdx]
                Exhaustive.collection(dtos)
                    .checkAll { body ->
                        shouldThrow<HttpClientResponseException> {
                            val request = HttpRequest.PUT("/v1/cases/${case.code}", body)
                            val response = client.toBlocking().exchange(request, CaseResponse::class.java)

                            response.status() shouldBe HttpStatus.BAD_REQUEST
                        }
                    }
            }

            it("[404] returns NOT_FOUND from PUT /v1/cases/{code}") {
                val body = CaseTestDto(
                    doctorFirstName = Arb.harryPotterCharacter().toString(),
                    doctorLastName = Arb.harryPotterCharacter().toString(),
                    patientFirstName = Arb.harryPotterCharacter().toString(),
                    patientLastName = Arb.harryPotterCharacter().toString(),
                    caseName = Arb.stringPattern(pattern = ".{5,30}").next(),
                )
                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.PATCH("/v1/cases/non-existing-case", body)
                    val response = client.toBlocking().exchange(request, CaseResponse::class.java)

                    response.status() shouldBe HttpStatus.BAD_REQUEST
                }
            }
        }

        describe("DELETE /v1/cases/{code}") {
            it("[204] deletes a case") {
                val caseIdx = Random.nextInt(0, cases.size - 1)
                val case = cases[caseIdx]
                var dbCase = caseRepository.findOneByCode(case.code)

                dbCase.isPresent shouldBe true

                val request = HttpRequest.DELETE<Any>("/v1/cases/${case.code}")
                val response = client.toBlocking().exchange(request, CaseResponse::class.java)
                dbCase = caseRepository.findOneByCode(case.code)

                response.status() shouldBe HttpStatus.NO_CONTENT
                dbCase.isPresent shouldBe false
                response.body() shouldBe null
            }

            it("[204] soft-deletes a case: it disappears from the API but its row and exports stay") {
                val case = caseRepository.findOneByCode(cases[0].code).get()
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/export", ExportTestBody(caseCode = case.code, caseTypes = listOf("Veneer"))),
                    CaseExportResponseDto::class.java
                )

                client.toBlocking().exchange(HttpRequest.DELETE<Any>("/v1/cases/${case.code}"), CaseResponse::class.java)

                val getError = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(HttpRequest.GET<Any>("/v1/cases/${case.code}"), CaseResponse::class.java)
                }
                getError.status shouldBe HttpStatus.NOT_FOUND

                val listed = client.toBlocking().exchange(
                    HttpRequest.GET<PaginatedCasesListResponse>("/v1/cases?searchText=${case.code}&size=100"),
                    PaginatedCasesListResponse::class.java
                ).body()
                listed.items.map { it.code } shouldNotContain case.code

                caseRepository.existsByCodeIncludingDeleted(case.code) shouldBe true
                caseHistoryRepository.countByCaseIdAndEventType(case.id, CaseEventType.CASE_EXPORTED) shouldBe 1
                caseHistoryRepository.countByCaseIdAndEventType(case.id, CaseEventType.CASE_DELETED) shouldBe 1
            }

            it("[404] deleting an already deleted case") {
                val case = cases[1]
                client.toBlocking().exchange(HttpRequest.DELETE<Any>("/v1/cases/${case.code}"), CaseResponse::class.java)

                val error = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(HttpRequest.DELETE<Any>("/v1/cases/${case.code}"), CaseResponse::class.java)
                }
                error.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[200] a deleted refinement disappears from its parent's linked cases") {
                val parent = caseRepository.findOneByCode(cases[2].code).get()
                val refinement = caseRepository.findOneByCode(cases[3].code).get()
                caseLinkRepository.save(CaseLink.of(refinement.id, parent.id, CaseLinkRelation.REFINED_CASE))

                client.toBlocking().exchange(HttpRequest.DELETE<Any>("/v1/cases/${refinement.code}"), CaseResponse::class.java)

                val parentResponse = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/cases/${parent.code}"),
                    CaseResponse::class.java
                ).body()
                parentResponse.linkedCases shouldBe emptyList()
            }

            it("[423] fails to delete a locked case by another user") {
                val caseIdx = Random.nextInt(0, cases.size - 1)
                val case = cases[caseIdx]

                // Lock the case by a different user (simulate by changing the lockedByUid in database)
                val dbCase = caseRepository.findOneByCode(case.code).get()
                val differentUserUid = UUID.fromString("00000000-0000-0000-0000-000000000095")
                val lockedCase = dbCase.copy(
                    isLocked = true,
                    lockedByUid = differentUserUid,
                    lockedAt = OffsetDateTime.now()
                )
                caseRepository.update(lockedCase)

                // Try to delete the case - should fail because it's locked by another user
                val exception = shouldThrow<HttpClientResponseException> {
                    val deleteRequest = HttpRequest.DELETE<Any>("/v1/cases/${case.code}")
                    client.toBlocking().exchange(deleteRequest, CaseResponse::class.java)
                }
                exception.status shouldBe HttpStatus.LOCKED
            }

            it("[423] admin cannot delete case locked by another user") {
                val caseIdx = Random.nextInt(0, cases.size - 1)
                val case = cases[caseIdx]

                // Lock the case by a different user (simulate by changing the lockedByUid in database)
                val dbCase = caseRepository.findOneByCode(case.code).get()
                val differentUserUid = UUID.fromString("00000000-0000-0000-0000-000000000099")
                val lockedCase = dbCase.copy(
                    isLocked = true,
                    lockedByUid = differentUserUid,
                    lockedAt = OffsetDateTime.now()
                )
                caseRepository.update(lockedCase)

                // Switch to admin user
                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "admin-user"
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                // Admin should NOT be able to delete the locked case
                val exception = shouldThrow<HttpClientResponseException> {
                    val deleteRequest = HttpRequest.DELETE<Any>("/v1/cases/${case.code}")
                    client.toBlocking().exchange(deleteRequest, CaseResponse::class.java)
                }
                exception.status shouldBe HttpStatus.LOCKED

                // Verify case is still in database
                val stillExistingCase = caseRepository.findOneByCode(case.code)
                stillExistingCase.isPresent shouldBe true
            }

            it("[404] returns NOT_FOUND from DELETE /v1/cases/{code}") {
                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.DELETE<Any>("/v1/cases/non-existing-case")
                    val response = client.toBlocking().exchange(request, CaseResponse::class.java)

                    response.status() shouldBe HttpStatus.NOT_FOUND
                }
            }
        }

        describe("POST /v1/cases/{code}/lock") {
            it("[200] locks a case") {
                val caseIdx = Random.nextInt(0, cases.size - 1)
                val case = cases[caseIdx]

                val request = HttpRequest.POST("/v1/cases/${case.code}/lock", "")

                val response = client.toBlocking().exchange(request, LockStateDto::class.java)
                val responseBody = response.body()
                val dbCase = caseRepository.findOneByCode(case.code).get()

                response.status() shouldBe HttpStatus.OK
                responseBody.isLocked shouldBe true
                responseBody.isAlreadyLockedByCurrentUser shouldBe false
                responseBody.canBeUnlocked shouldBe true

                dbCase.isLocked shouldBe true
                dbCase.lockedByUid shouldBe TEST_USER_UID
                dbCase.lockedAt shouldNotBe null

                val historyPage = caseHistoryRepository.findAllByCaseCode(case.code, Pageable.unpaged())
                val events = historyPage.toList()
                val lockedEvent = events.find { it.eventType == CaseEventType.CASE_LOCKED }
                lockedEvent?.let {
                    it.actorUid shouldBe TEST_USER_UID
                    it.payload.size shouldBe 1
                    it.payload.getValue("username") shouldBe "Test User"
                } ?: error("Expected CASE_LOCKED event not found")
            }

            it("[200] returns OK when re-locking a case by same account") {
                val caseIdx = Random.nextInt(0, cases.size - 1)
                val case = cases[caseIdx]

                // First lock
                val firstLockRequest = HttpRequest.POST("/v1/cases/${case.code}/lock", "")
                val firstResponse = client.toBlocking().exchange(firstLockRequest, LockStateDto::class.java)

                firstResponse.status() shouldBe HttpStatus.OK
                firstResponse.body().isLocked shouldBe true
                firstResponse.body().isAlreadyLockedByCurrentUser shouldBe false

                // Second lock attempt by same account
                val secondLockRequest = HttpRequest.POST("/v1/cases/${case.code}/lock", "")
                val secondResponse = client.toBlocking().exchange(secondLockRequest, LockStateDto::class.java)

                secondResponse.status() shouldBe HttpStatus.OK
                secondResponse.body().isLocked shouldBe true
                secondResponse.body().isAlreadyLockedByCurrentUser shouldBe true
                secondResponse.body().canBeUnlocked shouldBe true

                // Verify database state remains the same
                val dbCase = caseRepository.findOneByCode(case.code).get()
                dbCase.isLocked shouldBe true
                dbCase.lockedByUid shouldBe TEST_USER_UID
                dbCase.lockedAt shouldNotBe null
            }

            it("[404] returns NOT_FOUND when locking a non-existing case") {
                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases/non-existing-case/lock", "")

                    val response = client.toBlocking().exchange(request, CaseResponse::class.java)

                    response.status() shouldBe HttpStatus.NOT_FOUND
                }
            }
        }

        describe("DELETE /v1/cases/{code}/lock") {
            it("[204] unlocks a case") {
                val caseIdx = Random.nextInt(0, cases.size - 1)
                val case = cases[caseIdx]

                val lockRequest = HttpRequest.POST("/v1/cases/${case.code}/lock", "")
                client.toBlocking().exchange(lockRequest, LockStateDto::class.java)

                val unlockRequest = HttpRequest.DELETE<Any>("/v1/cases/${case.code}/lock")
                val response = client.toBlocking().exchange(unlockRequest, CaseResponse::class.java)
                val dbCase = caseRepository.findOneByCode(case.code).get()

                response.status() shouldBe HttpStatus.NO_CONTENT
                response.body() shouldBe null

                dbCase.isLocked shouldBe false
                dbCase.lockedByUid shouldBe null
                dbCase.lockedAt shouldBe null

                val historyPage = caseHistoryRepository.findAllByCaseCode(case.code, Pageable.unpaged())
                val events = historyPage.toList()
                val unlockedEvent = events.find { it.eventType == CaseEventType.CASE_UNLOCKED }
                unlockedEvent?.let {
                    it.actorUid shouldBe TEST_USER_UID
                    it.payload.size shouldBe 1
                    it.payload.getValue("username") shouldBe "Test User"
                } ?: error("Expected CASE_UNLOCKED event not found")
            }

            it("[404] returns NOT_FOUND when unlocking a non-existing case") {
                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.DELETE<Any>("/v1/cases/non-existing-case/lock")
                    val response = client.toBlocking().exchange(request, CaseResponse::class.java)

                    response.status() shouldBe HttpStatus.NOT_FOUND
                }
            }
        }

        describe("GET /v1/cases/{code}/lock") {
            it("[200] returns lock status for a case") {
                val caseIdx = Random.nextInt(0, cases.size - 1)
                val case = cases[caseIdx]

                var request = HttpRequest.GET<Any>("/v1/cases/${case.code}/lock")
                var response = client.toBlocking().exchange(request, LockStateDto::class.java)

                response.status() shouldBe HttpStatus.OK
                response.body().isLocked shouldBe false
                response.body().canBeUnlocked shouldBe false

                val lockRequest = HttpRequest.POST("/v1/cases/${case.code}/lock", "")
                client.toBlocking().exchange(lockRequest, LockStateDto::class.java)

                request = HttpRequest.GET<Any>("/v1/cases/${case.code}/lock")
                response = client.toBlocking().exchange(request, LockStateDto::class.java)

                response.status() shouldBe HttpStatus.OK
                response.body().isLocked shouldBe true
                response.body().canBeUnlocked shouldBe true
            }

            it("[404] returns NOT_FOUND when checking lock status of a non-existing case") {
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.GET<Any>("/v1/cases/non-existing-case/lock")
                    client.toBlocking().exchange(request, LockStateDto::class.java)
                }
                exception.status shouldBe HttpStatus.NOT_FOUND
            }
        }

        describe("AccountUid access control") {
            val foreignAccountUid = UUID.fromString("10000000-0000-0000-0000-000000000000")
            val authMock = mockkClass(Authentication::class)

            beforeTest {
                every { authMock.name } returns "test-user"
                every { authMock.roles } returns listOf(Permission.CASES_READ, Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )

                every { securityService.authentication } returns Optional.of(authMock)
            }

            it("[403] user cannot get case of another account") {
                val foreignCase = Case(
                    code = "foreign-case",
                    doctorFirstName = "Dr",
                    doctorLastName = "Alien",
                    patientFirstName = "X",
                    patientLastName = "Y",
                    externalId = "ref-foreign",
                    accountUid = foreignAccountUid
                )
                caseRepository.save(foreignCase)
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.GET<CaseResponse>("/v1/cases/${foreignCase.code}")
                    client.toBlocking().exchange(request, CaseResponse::class.java)
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[403] user cannot update case of another account") {
                val foreignCase = Case(
                    code = "foreign-case2",
                    doctorFirstName = "Dr",
                    doctorLastName = "Alien2",
                    patientFirstName = "X2",
                    patientLastName = "Y2",
                    externalId = "ref-foreign2",
                    accountUid = foreignAccountUid,
                    description = "This is a foreign case description"
                )
                caseRepository.save(foreignCase)
                val body = CaseTestDto("A", "B", "C", "D", caseName = "Test Case")
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.PUT("/v1/cases/${foreignCase.code}", body)
                    client.toBlocking().exchange(request, CaseResponse::class.java)
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[403] user cannot delete case of another account") {
                val foreignCase = Case(
                    code = "foreign-case3",
                    doctorFirstName = "Dr",
                    doctorLastName = "Alien3",
                    patientFirstName = "X3",
                    patientLastName = "Y3",
                    externalId = "ref-foreign3",
                    accountUid = foreignAccountUid,
                    description = "This is a foreign case description"
                )
                caseRepository.save(foreignCase)
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.DELETE<Any>("/v1/cases/${foreignCase.code}")
                    client.toBlocking().exchange(request, CaseResponse::class.java)
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[403] user cannot lock case of another account") {
                val foreignCase = Case(
                    code = "foreign-case4",
                    doctorFirstName = "Dr",
                    doctorLastName = "Alien4",
                    patientFirstName = "X4",
                    patientLastName = "Y4",
                    externalId = "ref-foreign4",
                    accountUid = foreignAccountUid,
                    description = "This is a foreign case description"
                )
                caseRepository.save(foreignCase)
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases/${foreignCase.code}/lock", "")
                    client.toBlocking().exchange(request, CaseResponse::class.java)
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[200] root user can get, update, delete, lock any case") {
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)

                val foreignCase = Case(
                    code = "fk-case-root",
                    doctorFirstName = "Dr",
                    doctorLastName = "AlienRoot",
                    patientFirstName = "X",
                    patientLastName = "Y",
                    externalId = "ref-root",
                    accountUid = foreignAccountUid
                )
                caseRepository.save(foreignCase)
                // get
                val getResp = client.toBlocking().exchange(HttpRequest.GET<CaseResponse>("/v1/cases/${foreignCase.code}"), CaseResponse::class.java)
                getResp.status() shouldBe HttpStatus.OK
                // update
                val body = CaseTestDto("A", "B", "C", "D", caseName = "Test Case")
                val updResp = client.toBlocking().exchange(HttpRequest.PUT("/v1/cases/${foreignCase.code}", body), CaseResponse::class.java)
                updResp.status() shouldBe HttpStatus.OK
                // lock
                val lockResp = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${foreignCase.code}/lock", ""),
                    LockStateDto::class.java
                )
                lockResp.status() shouldBe HttpStatus.OK
                // delete
                val delResp = client.toBlocking().exchange(HttpRequest.DELETE<Any>("/v1/cases/${foreignCase.code}"), CaseResponse::class.java)
                delResp.status() shouldBe HttpStatus.NO_CONTENT
            }

            it("[403] second user with same accountUid cannot unlock case locked by first user") {
                val firstUserUid = TEST_USER_UID
                val secondUserUid = UUID.fromString("00000000-0000-0000-0000-000000000003")
                val authMockFirstUser = mockkClass(Authentication::class)
                val authMockSecondUser = mockkClass(Authentication::class)

                // First user locks the case
                every { authMockFirstUser.name } returns "first-user"
                every { authMockFirstUser.roles } returns listOf(Permission.CASES_READ, Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMockFirstUser.attributes } returns mapOf(
                    "userUid" to firstUserUid,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMockFirstUser)

                val testCase = cases[0] // Use an existing case from the same account

                // First user locks the case
                val lockRequest = HttpRequest.POST("/v1/cases/${testCase.code}/lock", "")
                client.toBlocking().exchange(lockRequest, LockStateDto::class.java)

                // Now the second user tries to unlock the case
                every { authMockSecondUser.name } returns "second-user"
                every { authMockSecondUser.roles } returns listOf(Permission.CASES_READ, Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMockSecondUser.attributes } returns mapOf(
                    "userUid" to secondUserUid,
                    "accountUid" to TEST_ACCOUNT_UID, // Same accountUid
                )
                every { securityService.authentication } returns Optional.of(authMockSecondUser)

                val exception = shouldThrow<HttpClientResponseException> {
                    val unlockRequest = HttpRequest.DELETE<Any>("/v1/cases/${testCase.code}/lock")
                    client.toBlocking().exchange(unlockRequest, LockStateDto::class.java)
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
            }
        }

        describe("POST /v1/cases/export") {
            beforeTest {
                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "test-user"
                every { authMock.roles } returns listOf(Permission.CASES_READ, Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                    "accountName" to "Test Account",
                )
                every { securityService.authentication } returns Optional.of(authMock)
            }

            it("[200] calls billing for each case type and writes CASE_EXPORTED to history per type") {
                val case = cases[0]
                val caseTypes = listOf("Veneer", "Orthodontic")
                billingMock.nextResponses = listOf(
                    PerformOperationResponseDto(
                        chargedCredits = BigDecimal("2.50"),
                        balanceAfter = BigDecimal("97.50"),
                    ),
                    PerformOperationResponseDto(
                        chargedCredits = BigDecimal("3.00"),
                        balanceAfter = BigDecimal("94.50"),
                    ),
                )

                val request = HttpRequest.POST(
                    "/v1/cases/export",
                    ExportTestBody(caseCode = case.code, caseTypes = caseTypes)
                )
                val response = client.toBlocking().exchange(request, CaseExportResponseDto::class.java)

                response.status() shouldBe HttpStatus.OK
                val body = response.body()
                body.case.code shouldBe case.code
                body.billing.charges.size shouldBe 2
                body.billing.charges[0].caseType shouldBe "Veneer"
                body.billing.charges[0].chargedCredits shouldBe BigDecimal("2.50")
                body.billing.charges[0].balanceAfter shouldBe BigDecimal("97.50")
                body.billing.charges[1].caseType shouldBe "Orthodontic"
                body.billing.charges[1].chargedCredits shouldBe BigDecimal("3.00")
                body.billing.charges[1].balanceAfter shouldBe BigDecimal("94.50")

                billingMock.capturedRequests.size shouldBe 2
                billingMock.capturedRequests[0].operationCode shouldBe "caseExport:Veneer"
                billingMock.capturedRequests[0].sourceReference shouldBe case.code
                billingMock.capturedRequests[0].idempotencyKey.startsWith("caseExport:${case.code}:") shouldBe true
                billingMock.capturedRequests[1].operationCode shouldBe "caseExport:Orthodontic"
                billingMock.capturedRequests[1].sourceReference shouldBe case.code
                billingMock.capturedRequests[1].idempotencyKey.startsWith("caseExport:${case.code}:") shouldBe true

                val historyPage = caseHistoryRepository.findAllByCaseCode(case.code, Pageable.unpaged())
                val exportedEvents = historyPage.toList().filter { it.eventType == CaseEventType.CASE_EXPORTED }
                exportedEvents.size shouldBe 2
                exportedEvents.all { it.actorUid == TEST_USER_UID } shouldBe true
                exportedEvents.map { it.payload.getValue("caseType") }.toSet() shouldBe setOf("Veneer", "Orthodontic")
            }

            it("does not bill a refinement export when fewer than 2 other refinements have been exported") {
                val parent = caseRepository.save(
                    Case(
                        code = "exp-parent-1",
                        doctorFirstName = "Dr", doctorLastName = "P",
                        patientFirstName = "Pat", patientLastName = "P",
                        accountUid = TEST_ACCOUNT_UID, caseName = "Parent",
                    )
                )
                val refinement = caseRepository.save(
                    Case(
                        code = "exp-ref-1",
                        doctorFirstName = "Dr", doctorLastName = "P",
                        patientFirstName = "Pat", patientLastName = "P",
                        accountUid = TEST_ACCOUNT_UID, caseName = "Parent",
                    )
                )
                caseLinkRepository.save(CaseLink.of(refinement.id, parent.id, CaseLinkRelation.REFINED_CASE))

                val request = HttpRequest.POST(
                    "/v1/cases/export",
                    ExportTestBody(caseCode = refinement.code, caseTypes = listOf("Veneer"))
                )
                val response = client.toBlocking().exchange(request, CaseExportResponseDto::class.java)

                response.status() shouldBe HttpStatus.OK
                response.body().billing.charges.size shouldBe 0
                billingMock.capturedRequests.size shouldBe 0

                val historyPage = caseHistoryRepository.findAllByCaseCode(refinement.code, Pageable.unpaged())
                historyPage.toList().count { it.eventType == CaseEventType.CASE_EXPORTED } shouldBe 1

                caseRepository.findOneByCode(refinement.code).get().isChargeable shouldBe false
                caseRepository.findOneByCode(parent.code).get().isChargeable shouldBe true
            }

            it("bills the third exported refinement of the same case, but not the first two") {
                val parent = caseRepository.save(
                    Case(
                        code = "exp-parent-2",
                        doctorFirstName = "Dr", doctorLastName = "P",
                        patientFirstName = "Pat", patientLastName = "P",
                        accountUid = TEST_ACCOUNT_UID, caseName = "Parent",
                    )
                )
                val refinements = listOf("exp-ref-2a", "exp-ref-2b", "exp-ref-2c", "exp-ref-2d").map { code ->
                    val refinement = caseRepository.save(
                        Case(
                            code = code,
                            doctorFirstName = "Dr", doctorLastName = "P",
                            patientFirstName = "Pat", patientLastName = "P",
                            accountUid = TEST_ACCOUNT_UID, caseName = "Parent",
                        )
                    )
                    caseLinkRepository.save(CaseLink.of(refinement.id, parent.id, CaseLinkRelation.REFINED_CASE))
                    refinement
                }

                fun export(code: String) = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/export", ExportTestBody(caseCode = code, caseTypes = listOf("Veneer"))),
                    CaseExportResponseDto::class.java
                )

                export(refinements[0].code).body().billing.charges.size shouldBe 0
                export(refinements[1].code).body().billing.charges.size shouldBe 0
                billingMock.capturedRequests.size shouldBe 0
                caseRepository.findOneByCode(refinements[0].code).get().isChargeable shouldBe false
                caseRepository.findOneByCode(refinements[1].code).get().isChargeable shouldBe false

                val response = export(refinements[2].code)
                response.status() shouldBe HttpStatus.OK
                response.body().billing.charges.size shouldBe 1
                billingMock.capturedRequests.size shouldBe 1
                billingMock.capturedRequests[0].operationCode shouldBe "caseExport:Veneer"
                billingMock.capturedRequests[0].sourceReference shouldBe refinements[2].code
                caseRepository.findOneByCode(refinements[2].code).get().isChargeable shouldBe true

                caseRepository.findOneByCode(refinements[3].code).get().isChargeable shouldBe true
            }

            it("still counts deleted exported refinements toward the free refinement threshold") {
                val parent = caseRepository.save(
                    Case(
                        code = "exp-parent-del",
                        doctorFirstName = "Dr", doctorLastName = "P",
                        patientFirstName = "Pat", patientLastName = "P",
                        accountUid = TEST_ACCOUNT_UID, caseName = "Parent",
                    )
                )
                val refinements = listOf("exp-ref-del-a", "exp-ref-del-b", "exp-ref-del-c").map { code ->
                    val refinement = caseRepository.save(
                        Case(
                            code = code,
                            doctorFirstName = "Dr", doctorLastName = "P",
                            patientFirstName = "Pat", patientLastName = "P",
                            accountUid = TEST_ACCOUNT_UID, caseName = "Parent",
                        )
                    )
                    caseLinkRepository.save(CaseLink.of(refinement.id, parent.id, CaseLinkRelation.REFINED_CASE))
                    refinement
                }

                fun export(code: String) = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/export", ExportTestBody(caseCode = code, caseTypes = listOf("Veneer"))),
                    CaseExportResponseDto::class.java
                )

                export(refinements[0].code)
                export(refinements[1].code)
                refinements.take(2).forEach {
                    client.toBlocking().exchange(HttpRequest.DELETE<Any>("/v1/cases/${it.code}"), CaseResponse::class.java)
                }

                export(refinements[2].code).body().billing.charges.size shouldBe 1
                caseRepository.findOneByCode(refinements[2].code).get().isChargeable shouldBe true
            }

            it("marks an exported case that is not a refinement as chargeable") {
                val case = cases[0]

                val request = HttpRequest.POST(
                    "/v1/cases/export",
                    ExportTestBody(caseCode = case.code, caseTypes = listOf("Veneer"))
                )
                client.toBlocking().exchange(request, CaseExportResponseDto::class.java)

                caseRepository.findOneByCode(case.code).get().isChargeable shouldBe true
            }

            it("[404] returns NOT_FOUND when case does not exist") {
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/export",
                        ExportTestBody(caseCode = "non-existing-case", caseTypes = listOf("Veneer"))
                    )
                    client.toBlocking().exchange(request, CaseExportResponseDto::class.java)
                }
                exception.status shouldBe HttpStatus.NOT_FOUND
                billingMock.capturedRequests.size shouldBe 0
            }

            it("[400] fails when caseTypes is empty") {
                val case = cases[0]
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/export",
                        ExportTestBody(caseCode = case.code, caseTypes = emptyList())
                    )
                    client.toBlocking().exchange(request, CaseExportResponseDto::class.java)
                }
                exception.status shouldBe HttpStatus.BAD_REQUEST
                billingMock.capturedRequests.size shouldBe 0
            }

            it("[400] fails when any caseType is blank") {
                val case = cases[0]
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/export",
                        ExportTestBody(caseCode = case.code, caseTypes = listOf("Veneer", ""))
                    )
                    client.toBlocking().exchange(request, CaseExportResponseDto::class.java)
                }
                exception.status shouldBe HttpStatus.BAD_REQUEST
                billingMock.capturedRequests.size shouldBe 0
            }

            it("[423] fails to export a case locked by another user") {
                val case = cases[0]
                val differentUserUid = UUID.fromString("00000000-0000-0000-0000-000000000094")
                val dbCase = caseRepository.findOneByCode(case.code).get()
                caseRepository.update(
                    dbCase.copy(
                        isLocked = true,
                        lockedByUid = differentUserUid,
                        lockedAt = OffsetDateTime.now(),
                    )
                )

                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/export",
                        ExportTestBody(caseCode = case.code, caseTypes = listOf("Veneer"))
                    )
                    client.toBlocking().exchange(request, CaseExportResponseDto::class.java)
                }
                exception.status shouldBe HttpStatus.LOCKED
                billingMock.capturedRequests.size shouldBe 0
            }

            it("[403] user cannot export case of another account") {
                val foreignAccountUid = UUID.fromString("10000000-0000-0000-0000-000000000000")
                val foreignCase = Case(
                    code = "fk-exp-case",
                    doctorFirstName = "Dr",
                    doctorLastName = "Alien",
                    patientFirstName = "X",
                    patientLastName = "Y",
                    accountUid = foreignAccountUid,
                    caseName = "Foreign"
                )
                caseRepository.save(foreignCase)

                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/export",
                        ExportTestBody(caseCode = foreignCase.code, caseTypes = listOf("Veneer"))
                    )
                    client.toBlocking().exchange(request, CaseExportResponseDto::class.java)
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
                billingMock.capturedRequests.size shouldBe 0
            }

            it("rolls back history when billing call fails") {
                val case = cases[0]
                billingMock.failure = RuntimeException("billing down")

                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/export",
                        ExportTestBody(caseCode = case.code, caseTypes = listOf("Veneer"))
                    )
                    client.toBlocking().exchange(request, CaseExportResponseDto::class.java)
                }

                val historyPage = caseHistoryRepository.findAllByCaseCode(case.code, Pageable.unpaged())
                historyPage.toList().any { it.eventType == CaseEventType.CASE_EXPORTED } shouldBe false
            }

            it("does not call billing twice for the same caseType, but does again after exports/reset") {
                val case = cases[0]

                fun export() = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/export", ExportTestBody(case.code, listOf("Veneer"))),
                    CaseExportResponseDto::class.java
                )

                // First export charges billing once.
                export()
                billingMock.capturedRequests.size shouldBe 1

                // Re-exporting the same caseType must not charge billing again.
                export()
                billingMock.capturedRequests.size shouldBe 1

                // Reset the exported history, then the next export charges billing again.
                val reset = client.toBlocking().exchange(
                    HttpRequest.POST<Any>("/v1/cases/${case.code}/exports/reset", null),
                    CaseExportResetResponseDto::class.java
                )
                reset.body().resetCount shouldBeGreaterThanOrEqual 1

                export()
                billingMock.capturedRequests.size shouldBe 2
            }
        }

        describe("POST /v1/cases/{code}/copy") {
            it("[201] root admin successfully copies case to another account") {
                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "root-admin"
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                val sourceCase = cases[0]
                val targetAccountUid = UUID.fromString("20000000-0000-0000-0000-000000000000")

                val request = HttpRequest.POST(
                    "/v1/cases/${sourceCase.code}/copy",
                    mapOf("targetAccountUid" to targetAccountUid)
                )
                val response = client.toBlocking().exchange(request, CaseResponse::class.java)
                val responseBody = response.body()

                response.status() shouldBe HttpStatus.CREATED
                responseBody.code shouldNotBe sourceCase.code
                responseBody.code shouldHaveMinLength 10
                responseBody.doctorFirstName shouldBe sourceCase.doctorFirstName
                responseBody.doctorLastName shouldBe sourceCase.doctorLastName
                responseBody.patientFirstName shouldBe sourceCase.patientFirstName
                responseBody.patientLastName shouldBe sourceCase.patientLastName
                responseBody.description shouldBe sourceCase.description
                responseBody.caseName shouldBe sourceCase.caseName
                responseBody.caseType shouldBe sourceCase.caseType
                responseBody.accountUid shouldBe targetAccountUid

                // Verify the copied case exists in the database
                val copiedCase = caseRepository.findOneByCode(responseBody.code)
                copiedCase.isPresent shouldBe true
                copiedCase.get().accountUid shouldBe targetAccountUid
                copiedCase.get().caseType shouldBe sourceCase.caseType
            }

            it("[403] non-root user cannot copy case to another account") {
                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "regular-user"
                every { authMock.roles } returns listOf(Permission.CASES_READ, Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                val sourceCase = cases[0]
                val targetAccountUid = UUID.fromString("20000000-0000-0000-0000-000000000000")

                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/${sourceCase.code}/copy",
                        mapOf("targetAccountUid" to targetAccountUid)
                    )
                    client.toBlocking().exchange(request, CaseResponse::class.java)
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[404] returns NOT_FOUND when copying non-existing case") {
                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "root-admin"
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                val targetAccountUid = UUID.fromString("20000000-0000-0000-0000-000000000000")

                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST(
                        "/v1/cases/non-existing-case/copy",
                        mapOf("targetAccountUid" to targetAccountUid)
                    )
                    client.toBlocking().exchange(request, CaseResponse::class.java)
                }
                exception.status shouldBe HttpStatus.NOT_FOUND
            }
        }

        describe("PUT /v1/cases/{code}/chargeable") {
            it("[200] root admin toggles the chargeable flag of a case") {
                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "root-admin"
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                val case = cases[0]

                val disabled = client.toBlocking().exchange(
                    HttpRequest.PUT("/v1/cases/${case.code}/chargeable", mapOf("isChargeable" to false)),
                    CaseResponse::class.java
                )
                disabled.status() shouldBe HttpStatus.OK
                disabled.body().isChargeable shouldBe false
                caseRepository.findOneByCode(case.code).get().isChargeable shouldBe false

                val history = caseHistoryRepository.findAllByCaseCode(case.code, Pageable.unpaged()).toList()
                    .filter { it.eventType == CaseEventType.CASE_UPDATED }
                history.map { it.payload["isChargeable"] } shouldBe listOf(false)

                val enabled = client.toBlocking().exchange(
                    HttpRequest.PUT("/v1/cases/${case.code}/chargeable", mapOf("isChargeable" to true)),
                    CaseResponse::class.java
                )
                enabled.body().isChargeable shouldBe true
                caseRepository.findOneByCode(case.code).get().isChargeable shouldBe true
            }

            it("[403] non-root user cannot change the chargeable flag") {
                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "regular-user"
                every { authMock.roles } returns listOf(Permission.CASES_READ, Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                val case = cases[0]

                val exception = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.PUT("/v1/cases/${case.code}/chargeable", mapOf("isChargeable" to false)),
                        CaseResponse::class.java
                    )
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
                caseRepository.findOneByCode(case.code).get().isChargeable shouldBe true
            }

            it("[404] returns NOT_FOUND when marking a non-existing case") {
                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "root-admin"
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                val exception = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.PUT("/v1/cases/non-existing/chargeable", mapOf("isChargeable" to false)),
                        CaseResponse::class.java
                    )
                }
                exception.status shouldBe HttpStatus.NOT_FOUND
            }
        }
    }
}
