package io.smileinspector.cms.controller

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.smileinspector.cms.config.CaseTableCleaner
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseResponse
import io.smileinspector.cms.repository.CaseRepository

@MicronautTest(transactional = false, environments = [Environment.TEST])
class LegacySyncFieldsCompatTest(
    val caseRepository: CaseRepository,
    private val caseTableCleaner: CaseTableCleaner,
    @Client("/") val client: HttpClient,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()

        init {
            postgres.start()
        }
    }

    init {
        register(postgres.instance.perProject())

        afterEach { caseTableCleaner.deleteAllCasesIncludingDeleted() }

        describe("POST /v1/cases with legacy sync fields in the body") {
            it("[201] accepts and ignores isSyncing/syncStartedByUid/syncStartedAt") {
                val json = """
                    {
                      "patientFirstName": "Legacy",
                      "patientLastName": "Client",
                      "caseName": "Legacy body case",
                      "caseType": "Retainer",
                      "isSyncing": true,
                      "syncStartedByUid": "00000000-0000-0000-0000-000000000001",
                      "syncStartedAt": "2024-01-01T00:00:00Z"
                    }
                """.trimIndent()

                val request = HttpRequest.POST("/v1/cases", json).contentType(MediaType.APPLICATION_JSON)
                val response = client.toBlocking().exchange(request, CaseResponse::class.java)

                response.status() shouldBe HttpStatus.CREATED
                response.body()!!.isSyncing shouldBe false

                val stored = caseRepository.findOneByCode(response.body()!!.code).get()
                stored.isSyncing shouldBe false
                stored.syncStartedByUid shouldBe null
                stored.syncStartedAt shouldBe null
            }
        }
    }
}
