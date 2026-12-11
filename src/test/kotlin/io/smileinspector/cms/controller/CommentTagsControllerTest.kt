package io.smileinspector.cms.controller

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.micronaut.context.env.Environment
import io.micronaut.core.type.Argument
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
import io.smileinspector.cms.dto.CommentTagListResponse
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseComment
import io.smileinspector.cms.entity.CaseEventType
import io.smileinspector.cms.repository.CaseCommentRepository
import io.smileinspector.cms.repository.CaseHistoryRepository
import io.smileinspector.cms.repository.CommentTagRepository
import io.smileinspector.cms.service.CaseService
import java.util.*

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CommentTagsControllerTest(
    @param:Client("/") private val client: HttpClient,
    private val caseService: CaseService,
    private val caseCommentRepository: CaseCommentRepository,
    private val commentTagRepository: CommentTagRepository,
    private val caseHistoryRepository: CaseHistoryRepository,
    val securityService: SecurityService
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()
        private val TEST_USER_UID = UUID.fromString("00000000-0000-0000-0000-000000000001")
        private val TEST_ACCOUNT_UID = UUID.fromString("00000000-0000-0000-0000-000000000002")
        private const val TEST_COMMENT_CONTENT = "This is a test comment"

        init {
            postgres.start()
        }
    }

    init {
        register(postgres.instance.perProject())

        describe("POST /v1/cases/{caseCode}/comments/{commentUid}/tags") {
            it("[201] create and update comment tags by commentUid") {
                val createdCase = createCase()
                val existedTags = createWithoutHiddenTags()
                val savedComment = createComment(createdCase.code, TEST_COMMENT_CONTENT, existedTags)
                val requestTags = createWithHiddenTags()

                // add list
                val addListRequest = HttpRequest.POST(
                    "/v1/cases/${createdCase.code}/comments/${savedComment.uid}/tags", requestTags
                )

                val addListResponse =
                    client.toBlocking().exchange(addListRequest, Any::class.java)
                addListResponse.status() shouldBe HttpStatus.CREATED

                // db state
                val listRequest = HttpRequest.GET<Any>(
                    "/v1/cases/${createdCase.code}/comments/${savedComment.uid}/tags"
                )

                val listResponse =
                    client.toBlocking().exchange(listRequest, Argument.of(CommentTagListResponse::class.java))

                listResponse.status() shouldBe HttpStatus.OK
                listResponse.body() shouldNotBe null
                val savedTags = listResponse.body().items
                savedTags.isNotEmpty() shouldBe true

                val savedTagsDtoList = savedTags.map {
                    CommentTagDto(
                        name = it.name,
                        value = it.value ?: "",
                        isHidden = it.isHidden
                    )
                }

                val expectedTags = listOf(
                    // unchanged
                    CommentTagDto("1", "1"),
                    // updated
                    CommentTagDto("2", "2.2"),
                    // updated
                    CommentTagDto("3", "3", true),
                    // created
                    CommentTagDto("4", "4")
                )
                savedTagsDtoList.toSet() shouldBe expectedTags.toSet()

                // history log
                val historyPage =
                    caseHistoryRepository.findAllByCaseCode(createdCase.code, Pageable.unpaged())
                val events = historyPage.toList()

                val addedEvent = events.filter { it.eventType == CaseEventType.COMMENT_TAGS_MODIFIED }
                    .maxByOrNull { it.createdAt }
                    ?: error("Expected COMMENT_TAGS_ADDED event not found")

                addedEvent.actorUid shouldBe TEST_USER_UID
                addedEvent.payload["commentUid"].toString() shouldBe savedComment.uid.toString()

                val payloadTags =
                    (addedEvent.payload["commentTags"] as List<*>)
                        .filterIsInstance<Map<String, String?>>()
                        .map { tag ->
                            val name = tag["name"].orEmpty()
                            val value = tag["value"]
                            if (value.isNullOrBlank()) name else "$name:$value"
                        }

                val expectedLoggedTags = savedTags
                    .filter { it.name != "1" } // unchanged tag
                    .map { tag ->
                        if (tag.value.isNullOrBlank()) tag.name else "${tag.name}:${tag.value}"
                    }
                payloadTags shouldContainExactlyInAnyOrder expectedLoggedTags
            }
        }

        describe("GET /v1/cases/{caseCode}/comments/{commentUid}/tags") {
            it("[404] the tags of a comment on a deleted case are not found") {
                val createdCase = createCase()
                val savedComment = createComment(createdCase.code, TEST_COMMENT_CONTENT, createWithoutHiddenTags())
                client.toBlocking().exchange(HttpRequest.DELETE<Any>("/v1/cases/${createdCase.code}"), Any::class.java)

                val error = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/comments/${savedComment.uid}/tags"),
                        Any::class.java
                    )
                }
                error.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[200] list comment tags by commentUid") {
                val createdCase = createCase()

                val existedTags = listOf(
                    CommentTagDto("1", "1", true),
                    CommentTagDto("2", "2", true),
                    CommentTagDto("3", "3", false)
                )

                val savedComment =
                    createComment(createdCase.code, TEST_COMMENT_CONTENT, existedTags)

                val request = HttpRequest.GET<Any>(
                    "/v1/cases/${createdCase.code}/comments/${savedComment.uid}/tags"
                )

                val response =
                    client.toBlocking().exchange(request, CommentTagListResponse::class.java)

                response.status() shouldBe HttpStatus.OK
                response.body() shouldNotBe null

                val responseTags = response.body().items
                val expected = existedTags.toSet()
                val actual = responseTags.map {
                    CommentTagDto(
                        name = it.name,
                        value = it.value ?: "",
                        isHidden = it.isHidden
                    )
                }.toSet()

                actual shouldBe expected
            }
        }

        describe("DELETE /v1/cases/{caseCode}/comments/{commentUid}/tags") {
            it("[204] delete all comment tags by commentUid") {
                val createdCase = createCase()
                val savedTags = listOf(
                    CommentTagDto("1", "1"),
                    CommentTagDto("2", "2", true)
                )
                val savedComment =
                    createComment(createdCase.code, TEST_COMMENT_CONTENT, savedTags)

                val request = HttpRequest.DELETE<Any>(
                    "/v1/cases/${createdCase.code}/comments/${savedComment.uid}/tags"
                )

                val response = client.toBlocking().exchange(request, Any::class.java)

                response.status() shouldBe HttpStatus.NO_CONTENT

                // db state
                val tagsAfterDelete = commentTagRepository.findByCommentId(savedComment.id)

                tagsAfterDelete.isEmpty() shouldBe true

                // history log
                val history =
                    caseHistoryRepository.findAllByCaseCode(createdCase.code, Pageable.UNPAGED)
                        .toList()

                val removedEvent =
                    history.find { it.eventType == CaseEventType.COMMENT_TAGS_REMOVED }
                        ?: error("Expected COMMENT_TAGS_REMOVED event not found")

                removedEvent.actorUid shouldBe TEST_USER_UID
                removedEvent.payload["commentUid"].toString() shouldBe savedComment.uid.toString()

                val payloadTags =
                    (removedEvent.payload["commentTags"] as List<*>)
                        .filterIsInstance<Map<String, String?>>()
                        .joinToString(", ") { tag ->
                            val name = tag["name"].orEmpty()
                            val value = tag["value"]
                            if (value.isNullOrBlank()) name else "$name:$value"
                        }

                val expectedLoggedTags = savedTags
                    .joinToString(", ") { tag ->
                        if (tag.value.isBlank()) tag.name else "${tag.name}:${tag.value}"
                    }
                payloadTags shouldBe expectedLoggedTags
            }
        }

        describe("AccountUid access control") {
            val foreignUserUid = UUID.fromString("10000000-0000-0000-0000-000000000000")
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

            it("[403] cannot delete comment tags if not created by comment creator") {
                val createdCase = createCase()
                val existedTags = createWithoutHiddenTags()
                val savedComment =
                    createComment(createdCase.code, TEST_COMMENT_CONTENT, existedTags)

                every { authMock.attributes } returns mapOf(
                    "userUid" to foreignUserUid,
                    "accountUid" to TEST_ACCOUNT_UID,
                )

                val request = HttpRequest.DELETE<Any>(
                    "/v1/cases/${createdCase.code}/comments/${savedComment.uid}/tags"
                )

                val exception = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(request, Any::class.java)
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
                exception.message shouldBe "Insufficient permissions to delete tags for comment. Case code: ${createdCase.code}"

                // db state unchanged
                val tagsAfter = commentTagRepository.findByCommentId(savedComment.id)
                tagsAfter.size shouldBe existedTags.size

                // no history
                val history =
                    caseHistoryRepository.findAllByCaseCode(createdCase.code, Pageable.unpaged())
                        .toList()
                history.none { it.eventType == CaseEventType.COMMENT_TAGS_REMOVED } shouldBe true
            }
        }
    }

    private suspend fun createCase(): Case {
        val caseDto = CaseDto(
            doctorFirstName = "Dr",
            doctorLastName = "Wilson",
            patientFirstName = "Bob",
            patientLastName = "Taylor",
            caseName = "Test Case delete tags"
        )
        return caseService.create(caseDto)
    }

    private suspend fun createComment(
        caseCode: String,
        content: String,
        tags: List<CommentTagDto>? = null
    ): CaseComment {
        val commentDto = CaseCommentDto(content = content, tags = tags ?: emptyList())
        val request = HttpRequest.POST("/v1/cases/$caseCode/comments", commentDto)
        val response = client.toBlocking().exchange(request, CaseCommentResponseDto::class.java)
        val responseBody = response.body()
        return caseCommentRepository.findByUid(responseBody.uid).get()
    }

    private fun createWithoutHiddenTags(): MutableList<CommentTagDto> {
        return mutableListOf(
            CommentTagDto(
                name = "1",
                value = "1"
            ),
            CommentTagDto(
                name = "2",
                value = "2"
            ),
            CommentTagDto(
                name = "3",
                value = "3"
            )
        )
    }

    private fun createWithHiddenTags(): List<CommentTagDto> {
        return listOf(
            CommentTagDto(
                name = "1",
                value = "1"
            ),
            CommentTagDto(
                name = "2",
                value = "2.2"
            ),
            CommentTagDto(
                name = "3",
                value = "3",
                isHidden = true
            ),
            CommentTagDto(
                name = "4",
                value = "4"
            )
        )
    }

}
