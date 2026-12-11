package io.smileinspector.cms.controller

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.micronaut.context.env.Environment
import io.micronaut.data.model.Pageable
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
import io.smileinspector.cms.dto.CaseCommentDto
import io.smileinspector.cms.dto.CaseCommentResponseDto
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.CommentTagDto
import io.smileinspector.cms.dto.PaginatedCommentsListResponse
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseComment
import io.smileinspector.cms.entity.CaseEventType
import io.smileinspector.cms.repository.CaseCommentRepository
import io.smileinspector.cms.repository.CaseHistoryRepository
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.service.CaseService
import java.util.*

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseCommentsControllerTest(
    @Client("/") private val client: HttpClient,
    private val caseService: CaseService,
    private val caseCommentRepository: CaseCommentRepository,
    private val caseRepository: CaseRepository,
    private val caseHistoryRepository: CaseHistoryRepository,
    val securityService: SecurityService,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()
        private const val TEST_COMMENT_CONTENT = "This is a test comment"
        private val TEST_USER_UID = UUID.fromString("00000000-0000-0000-0000-000000000001")
        private val TEST_ACCOUNT_UID = UUID.fromString("00000000-0000-0000-0000-000000000002")

        init {
            postgres.start()
        }
    }

    init {
        register(postgres.instance.perProject())

        describe("POST /v1/cases/{caseCode}/comments") {
            it("[201] creates a comment for a case") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Wilson",
                    patientFirstName = "Bob",
                    patientLastName = "Taylor",
                    caseName = "Test Case 1"
                )
                val createdCase = caseService.create(caseDto)
                val commentDto = CaseCommentDto(content = TEST_COMMENT_CONTENT)

                val request = HttpRequest.POST("/v1/cases/${createdCase.code}/comments", commentDto)
                val response = client.toBlocking().exchange(request, CaseCommentResponseDto::class.java)
                val responseBody = response.body()

                response.status() shouldBe HttpStatus.CREATED
                responseBody shouldNotBe null
                responseBody.content shouldBe TEST_COMMENT_CONTENT
                responseBody.createdByName shouldBe "Test User"
                responseBody.createdByUid shouldBe TEST_USER_UID

                val dbComment = caseCommentRepository.findByUid(responseBody.uid)
                dbComment.isPresent shouldBe true
                dbComment.get().content shouldBe TEST_COMMENT_CONTENT

                val historyPage = caseHistoryRepository.findAllByCaseCode(createdCase.code, Pageable.unpaged())
                val events = historyPage.toList()
                val addedEvent = events.find { it.eventType == CaseEventType.COMMENT_ADDED }
                addedEvent?.let {
                    it.actorUid shouldBe TEST_USER_UID
                    it.payload["commentUid"].toString() shouldBe responseBody.uid.toString()
                    it.payload["commentContent"] shouldBe TEST_COMMENT_CONTENT
                } ?: error("Expected COMMENT_ADDED event not found")
            }

            it("[400] fails to create a comment with empty content") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Davis",
                    patientFirstName = "Carol",
                    patientLastName = "White",
                    caseName = "Test Case 2"
                )
                val createdCase = caseService.create(caseDto)
                val commentDto = CaseCommentDto(content = "")

                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases/${createdCase.code}/comments", commentDto)
                    client.toBlocking().exchange(request, CaseCommentResponseDto::class.java)
                }.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[404] returns NOT_FOUND for non-existent case") {
                val commentDto = CaseCommentDto(content = TEST_COMMENT_CONTENT)

                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases/non-existent-case/comments", commentDto)
                    client.toBlocking().exchange(request, CaseCommentResponseDto::class.java)
                }.status shouldBe HttpStatus.NOT_FOUND
            }
        }

        describe("DELETE /v1/cases/{caseCode}/comments/{commentUid}") {
            it("[204] deletes a comment successfully") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Smith",
                    patientFirstName = "John",
                    patientLastName = "Doe",
                    caseName = "Test Case 3"
                )
                val createdCase = caseService.create(caseDto)
                val comment = createComment(createdCase.code, TEST_COMMENT_CONTENT)

                val request = HttpRequest.DELETE<Any>("/v1/cases/${createdCase.code}/comments/${comment.uid}")
                val response = client.toBlocking().exchange(request, String::class.java)

                response.status() shouldBe HttpStatus.NO_CONTENT

                val dbComment = caseCommentRepository.findByUid(comment.uid)
                dbComment.isPresent shouldBe false

                val historyPage = caseHistoryRepository.findAllByCaseCode(createdCase.code, Pageable.unpaged())
                val events = historyPage.toList()
                val removedEvent = events.find { it.eventType == CaseEventType.COMMENT_REMOVED }
                removedEvent?.let {
                    it.actorUid shouldBe TEST_USER_UID
                    it.payload["commentUid"].toString() shouldBe comment.uid.toString()
                    it.payload["commentContent"] shouldBe TEST_COMMENT_CONTENT
                } ?: error("Expected COMMENT_REMOVED event not found")
            }

            it("[404] returns NOT_FOUND for non-existent comment") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Brown",
                    patientFirstName = "Alice",
                    patientLastName = "Johnson",
                    caseName = "Test Case 4"
                )
                val createdCase = caseService.create(caseDto)
                val nonExistentCommentUid = UUID.randomUUID()

                shouldThrow<HttpClientResponseException> {
                    val request =
                        HttpRequest.DELETE<Any>("/v1/cases/${createdCase.code}/comments/$nonExistentCommentUid")
                    client.toBlocking().exchange(request, String::class.java)
                }.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[404] returns NOT_FOUND for non-existent case") {
                val nonExistentCommentUid = UUID.randomUUID()

                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.DELETE<Any>("/v1/cases/non-existent-case/comments/$nonExistentCommentUid")
                    client.toBlocking().exchange(request, String::class.java)
                }.status shouldBe HttpStatus.NOT_FOUND
            }
        }

        describe("GET /v1/cases/{caseCode}/comments") {
            it("[200] lists comments for a case") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Green",
                    patientFirstName = "Emma",
                    patientLastName = "Williams",
                    caseName = "Test Case 5"
                )
                val createdCase = caseService.create(caseDto)
                createComment(createdCase.code, "First test comment")
                createComment(createdCase.code, "Second test comment")

                val request = HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/comments")
                val response = client.toBlocking().exchange(request, PaginatedCommentsListResponse::class.java)
                val responseBody = response.body()

                response.status() shouldBe HttpStatus.OK
                responseBody shouldNotBe null
                responseBody.items.size shouldBe 2
                responseBody.totalCount shouldBe 2

                val commentContents = responseBody.items.map { it.content }
                commentContents.contains("First test comment") shouldBe true
                commentContents.contains("Second test comment") shouldBe true
            }

            it("[200] returns empty list for a case with no comments") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Black",
                    patientFirstName = "Michael",
                    patientLastName = "Brown",
                    caseName = "Test Case 6"
                )
                val createdCase = caseService.create(caseDto)

                val request = HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/comments")
                val response = client.toBlocking().exchange(request, PaginatedCommentsListResponse::class.java)
                val responseBody = response.body()

                response.status() shouldBe HttpStatus.OK
                responseBody shouldNotBe null
                responseBody.items.shouldBeEmpty()
                responseBody.totalCount shouldBe 0
            }

            it("[404] returns NOT_FOUND for non-existent case") {
                shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.GET<Any>("/v1/cases/non-existent-case/comments")
                    client.toBlocking().exchange(request, PaginatedCommentsListResponse::class.java)
                }.status shouldBe HttpStatus.NOT_FOUND
            }
        }

        describe("AccountUid access control") {
            val foreignAccountUid = UUID.fromString("10000000-0000-0000-0000-000000000000")
            val foreignUserUid = UUID.fromString("20000000-0000-0000-0000-000000000000")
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

            it("[403] user cannot create comment in case of another account") {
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
                val commentDto = CaseCommentDto(content = "test comment")
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases/${foreignCase.code}/comments", commentDto)
                    client.toBlocking().exchange(request, CaseCommentResponseDto::class.java)
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[403] user cannot view comments in case of another account") {
                val foreignCase = Case(
                    code = "foreign-case2",
                    doctorFirstName = "Dr",
                    doctorLastName = "Alien2",
                    patientFirstName = "X2",
                    patientLastName = "Y2",
                    externalId = "ref-foreign2",
                    accountUid = foreignAccountUid
                )
                caseRepository.save(foreignCase)
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.GET<Any>("/v1/cases/${foreignCase.code}/comments")
                    client.toBlocking().exchange(request, PaginatedCommentsListResponse::class.java)
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[403] user cannot delete comment in case of another account") {
                val foreignCase = Case(
                    code = "foreign-case3",
                    doctorFirstName = "Dr",
                    doctorLastName = "Alien3",
                    patientFirstName = "X3",
                    patientLastName = "Y3",
                    externalId = "ref-foreign3",
                    accountUid = foreignAccountUid
                )
                caseRepository.save(foreignCase)
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                val commentDto = CaseCommentDto(content = "test comment 2")
                val createResp = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${foreignCase.code}/comments", commentDto),
                    CaseCommentResponseDto::class.java
                )

                val commentUid = createResp.body().uid
                every { authMock.roles } returns listOf(Permission.CASES_READ, Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.DELETE<Any>("/v1/cases/${foreignCase.code}/comments/$commentUid")
                    client.toBlocking().exchange(request, String::class.java)
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[403] user cannot delete foreign comment") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Smith",
                    patientFirstName = "John",
                    patientLastName = "Doe",
                    caseName = "Test Case 8"
                )
                val createdCase = caseService.create(caseDto)
                val comment = createComment(createdCase.code, TEST_COMMENT_CONTENT)

                every { authMock.attributes } returns mapOf(
                    "userUid" to foreignUserUid,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.DELETE<Any>("/v1/cases/${createdCase.code}/comments/${comment.uid}")
                    client.toBlocking().exchange(request, String::class.java)
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[200/204] root user can create, view, delete comments in any case") {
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
                // create
                val commentDto = CaseCommentDto(content = "root comment")
                val createResp = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${foreignCase.code}/comments", commentDto),
                    CaseCommentResponseDto::class.java
                )
                createResp.status() shouldBe HttpStatus.CREATED
                val commentUid = createResp.body().uid
                // view
                val viewResp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/cases/${foreignCase.code}/comments"),
                    PaginatedCommentsListResponse::class.java
                )
                viewResp.status() shouldBe HttpStatus.OK
                // delete
                val delResp = client.toBlocking().exchange(
                    HttpRequest.DELETE<Any>("/v1/cases/${foreignCase.code}/comments/$commentUid"),
                    String::class.java
                )
                delResp.status() shouldBe HttpStatus.NO_CONTENT
            }
        }

        describe("Case comment with tags") {
            it("[200] list/delete comments for a case with tags") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Green",
                    patientFirstName = "Emma",
                    patientLastName = "Williams",
                    caseName = "Test Case 5"
                )
                val createdCase = caseService.create(caseDto)
                val revisionTagName1 = "revision1"
                val revisionTagValue1 = "tooth1"
                val revisionTagName2 = "revision2"

                //Create
                val savedTags = listOf(
                    CommentTagDto(revisionTagName1, revisionTagValue1),
                    CommentTagDto(revisionTagName2, "",true)
                )
                val createdCommentWithTags = createComment(
                    createdCase.code, "Test comment with tags", savedTags
                )

                //View
                val request = HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/comments")
                val response = client.toBlocking().exchange(request, PaginatedCommentsListResponse::class.java)
                val responseBody = response.body()

                response.status() shouldBe HttpStatus.OK
                responseBody shouldNotBe null
                responseBody.items.size shouldBe 1
                responseBody.totalCount shouldBe 1

               val responseTags = responseBody.items[0].tags
                val nonHiddenTag = responseTags[0]
                nonHiddenTag.name shouldBe revisionTagName1
                nonHiddenTag.value shouldBe revisionTagValue1
                nonHiddenTag.isHidden shouldBe false
                val hiddenTag = responseTags[1]
                hiddenTag.name shouldBe revisionTagName2
                hiddenTag.value shouldBe ""
                hiddenTag.isHidden shouldBe true

                //Delete
                val deleteResponse = client.toBlocking().exchange(
                    HttpRequest.DELETE<Any>("/v1/cases/${createdCase.code}/comments/${createdCommentWithTags.uid}"),
                    String::class.java
                )
                deleteResponse.status() shouldBe HttpStatus.NO_CONTENT

                // history log
                val history =
                    caseHistoryRepository.findAllByCaseCode(createdCase.code, Pageable.unpaged())
                        .toList()

                // add tags payload
                val addedEvent =
                    history.find { it.eventType == CaseEventType.COMMENT_TAGS_MODIFIED }
                        ?: error("Expected COMMENT_TAGS_ADDED event not found")

                addedEvent.actorUid shouldBe TEST_USER_UID
                addedEvent.payload["commentUid"].toString() shouldBe createdCommentWithTags.uid.toString()

                val payloadTagsAdded =
                    (addedEvent.payload["commentTags"] as List<*>)
                        .filterIsInstance<Map<String, String?>>()
                        .joinToString(", ") { tag ->
                            val name = tag["name"].orEmpty()
                            val value = tag["value"]
                            if (value.isNullOrBlank()) name else "$name:$value"
                        }

                val expectedLoggedTagsAdded = savedTags
                    .joinToString(", ") { tag ->
                        if (tag.value.isBlank()) tag.name else "${tag.name}:${tag.value}"
                    }
                payloadTagsAdded shouldBe expectedLoggedTagsAdded

                // delete tags payload
                val removedEvent =
                    history.find { it.eventType == CaseEventType.COMMENT_TAGS_REMOVED }
                        ?: error("Expected COMMENT_TAGS_REMOVED event not found")

                removedEvent.actorUid shouldBe TEST_USER_UID
                removedEvent.payload["commentUid"].toString() shouldBe createdCommentWithTags.uid.toString()

                val payloadTagsRemoved =
                    (removedEvent.payload["commentTags"] as List<*>)
                        .filterIsInstance<Map<String, String?>>()
                        .joinToString(", ") { tag ->
                            val name = tag["name"].orEmpty()
                            val value = tag["value"]
                            if (value.isNullOrBlank()) name else "$name:$value"
                        }

                val expectedLoggedTagsRemoved = savedTags
                    .joinToString(", ") { tag ->
                        if (tag.value.isBlank()) tag.name else "${tag.name}:${tag.value}"
                    }
                payloadTagsRemoved shouldBe expectedLoggedTagsRemoved
            }
        }
    }

    private suspend fun createComment(
        caseCode: String,
        content: String,
        tags: List<CommentTagDto>? = null
    ): CaseComment {
        val commentDto = CaseCommentDto(content = content, tags = tags?: emptyList())
        val request = HttpRequest.POST("/v1/cases/$caseCode/comments", commentDto)
        val response = client.toBlocking().exchange(request, CaseCommentResponseDto::class.java)
        val responseBody = response.body()
        return caseCommentRepository.findByUid(responseBody.uid).get()
    }
}
