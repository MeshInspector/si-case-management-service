package io.smileinspector.cms.controller

import io.kotest.core.spec.style.StringSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.extensions.testcontainers.perTest
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.test.annotation.MockBean
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.mockk.mockk
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.HealthCheckResponseDto
import io.smileinspector.cms.service.StorageService

@MicronautTest(transactional = false, environments = [Environment.TEST])
class HealthCheckControllerTest(@Client("/") val client: HttpClient) : StringSpec() {

    companion object {
        val postgres = PostgresTestContainer()

        init {
            postgres.start()
        }
    }

    init {
        register(postgres.instance.perProject())

        "returns OK to /status" {
            val response = client.toBlocking().exchange("/status", HealthCheckResponseDto::class.java)
            val body = response.body()

            response.status() shouldBe HttpStatus.OK
            body.status shouldBe "UP"
            body.message shouldBe "OK"
            body.application shouldBe "case-management-service"
        }

        "returns UP to /v1/cases/health when the database and S3 answer" {
            val response = client.toBlocking().exchange("/v1/cases/health", HealthCheckResponseDto::class.java)
            val body = response.body()

            response.status() shouldBe HttpStatus.OK
            body.status shouldBe "UP"
            body.application shouldBe "case-management-service"
        }
    }

    @MockBean(StorageService::class)
    fun storageService(): StorageService = mockk(relaxed = true)
}
