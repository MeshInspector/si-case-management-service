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
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.CaseResponse
import io.smileinspector.cms.dto.CaseTagDto
import io.smileinspector.cms.dto.CaseTagListResponse
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseTag
import io.smileinspector.cms.service.CaseService

// Account regions come from MockDynamoDbClientFactory: default "test-region", own "custom-region", public "public-region", all three enabled
@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseTagsControllerTest(
    @param:Client("/") private val client: HttpClient,
    private val caseService: CaseService,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()

        init {
            postgres.start()
        }
    }

    init {
        register(postgres.instance.perProject())

        describe("region tag on case creation") {
            it("uses the requested region and keeps other tags") {
                val case = createCase(listOf(CaseTagDto(CaseTag.REGION, "custom-region"), CaseTagDto("color", "red")))

                listTags(case.code) shouldBe mapOf(CaseTag.REGION to "custom-region", "color" to "red")
            }

            it("accepts a public region the account does not own") {
                val case = createCase(listOf(CaseTagDto(CaseTag.REGION, "public-region")))

                listTags(case.code) shouldBe mapOf(CaseTag.REGION to "public-region")
            }

            it("uses the account default region when no region is requested") {
                val case = createCase()

                listTags(case.code) shouldBe mapOf(CaseTag.REGION to "test-region")
            }

            it("rejects a region that is not available for the account") {
                shouldThrow<IllegalArgumentException> {
                    createCase(listOf(CaseTagDto(CaseTag.REGION, "hidden-region")))
                }
            }

            it("returns tags in the case response") {
                val case = createCase(listOf(CaseTagDto(CaseTag.REGION, "custom-region")))

                val response = client.toBlocking()
                    .retrieve(HttpRequest.GET<Any>("/v1/cases/${case.code}"), CaseResponse::class.java)

                response.tags.associate { it.name to it.value } shouldBe mapOf(CaseTag.REGION to "custom-region")
            }
        }

        describe("POST /v1/cases/{caseCode}/tags") {
            it("[201] adds and updates regular tags") {
                val case = createCase(listOf(CaseTagDto("color", "red")))

                val response = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${case.code}/tags", listOf(CaseTagDto("color", "blue"), CaseTagDto("size", "L"))),
                    Argument.of(CaseTagListResponse::class.java)
                )

                response.status() shouldBe HttpStatus.CREATED
                listTags(case.code) shouldBe mapOf(CaseTag.REGION to "test-region", "color" to "blue", "size" to "L")
            }

            it("[400] refuses to change the region tag") {
                val case = createCase()

                val error = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST("/v1/cases/${case.code}/tags", listOf(CaseTagDto(CaseTag.REGION, "custom-region"))),
                        Any::class.java
                    )
                }

                error.status shouldBe HttpStatus.BAD_REQUEST
                listTags(case.code) shouldBe mapOf(CaseTag.REGION to "test-region")
            }
        }

        describe("DELETE /v1/cases/{caseCode}/tags") {
            it("[204] deletes regular tags and keeps the region tag") {
                val case = createCase(listOf(CaseTagDto("color", "red")))

                val response = client.toBlocking().exchange(HttpRequest.DELETE<Any>("/v1/cases/${case.code}/tags"), Any::class.java)

                response.status() shouldBe HttpStatus.NO_CONTENT
                listTags(case.code) shouldBe mapOf(CaseTag.REGION to "test-region")
            }
        }
    }

    private suspend fun createCase(tags: List<CaseTagDto> = emptyList()): Case =
        caseService.create(
            CaseDto(
                patientFirstName = "Bob",
                patientLastName = "Taylor",
                caseName = "Case with tags",
                tags = tags,
            )
        )

    private fun listTags(caseCode: String): Map<String, String> =
        client.toBlocking()
            .retrieve(HttpRequest.GET<Any>("/v1/cases/$caseCode/tags"), CaseTagListResponse::class.java)
            .items.associate { it.name to it.value }
}
