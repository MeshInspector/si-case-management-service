package io.smileinspector.cms.storage.region

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient
import software.amazon.awssdk.services.dynamodb.model.AttributeValue
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse
import software.amazon.awssdk.services.dynamodb.model.ScanRequest
import software.amazon.awssdk.services.dynamodb.model.ScanResponse
import java.util.UUID
import java.util.concurrent.CompletableFuture

class AccountRegionRepositoryTest : StringSpec({

    fun response(item: Map<String, AttributeValue>) =
        CompletableFuture.completedFuture(GetItemResponse.builder().item(item).build())

    fun s(v: String) = AttributeValue.builder().s(v).build()

    "findAccountRegion returns the default and hidden regions" {
        val client = mockk<DynamoDbAsyncClient>()
        val repo = AccountRegionRepository(client, "account-region", "region-settings")
        val accountUid = UUID.randomUUID()
        every { client.getItem(any<GetItemRequest>()) } returns response(
            mapOf(
                "defaultRegion" to s("eu-central-1"),
                "hiddenRegions" to AttributeValue.builder().ss("ru").build(),
            ),
        )

        val accountRegion = runBlocking { repo.findAccountRegion(accountUid) }!!
        accountRegion shouldBe AccountRegion(accountUid, "eu-central-1", setOf("ru"))
    }

    "findAccountRegion returns the app and viewer domains of the account" {
        val client = mockk<DynamoDbAsyncClient>()
        val repo = AccountRegionRepository(client, "account-region", "region-settings")
        val accountUid = UUID.randomUUID()
        every { client.getItem(any<GetItemRequest>()) } returns response(
            mapOf(
                "appDomain" to s(" app.clinic.example.com "),
                "viewerDomain" to s("viewer.clinic.example.com"),
                "patientViewerDomain" to s("patient.clinic.example.com"),
                "embeddedViewerDomain" to s("embedded-viewer.clinic.example.com"),
            ),
        )

        runBlocking { repo.findAccountRegion(accountUid) } shouldBe AccountRegion(
            accountUid,
            null,
            appDomain = "app.clinic.example.com",
            viewerDomain = "viewer.clinic.example.com",
            patientViewerDomain = "patient.clinic.example.com",
            embeddedViewerDomain = "embedded-viewer.clinic.example.com",
        )
    }

    "findAccountRegion treats blank app and viewer domains as not set" {
        val client = mockk<DynamoDbAsyncClient>()
        val repo = AccountRegionRepository(client, "account-region", "region-settings")
        val accountUid = UUID.randomUUID()
        every { client.getItem(any<GetItemRequest>()) } returns response(
            mapOf(
                "appDomain" to s(""),
                "viewerDomain" to s(""),
                "patientViewerDomain" to s(" "),
                "embeddedViewerDomain" to s(""),
            ),
        )

        runBlocking { repo.findAccountRegion(accountUid) } shouldBe AccountRegion(accountUid, null)
    }

    "findPublicRegions returns region keys of public settings rows" {
        val client = mockk<DynamoDbAsyncClient>()
        val repo = AccountRegionRepository(client, "account-region", "region-settings")
        val request = slot<ScanRequest>()
        every { client.scan(capture(request)) } returns CompletableFuture.completedFuture(
            ScanResponse.builder().items(listOf(mapOf("region" to s("us-east-1")), mapOf("region" to s("eu-central-1")))).build(),
        )

        runBlocking { repo.findPublicRegions() } shouldBe setOf("us-east-1", "eu-central-1")
        request.captured.filterExpression() shouldBe "isPublic = :isPublic"
    }

    "findMirroredRegions returns the mirrored regions of accounts across scan pages" {
        val client = mockk<DynamoDbAsyncClient>()
        val repo = AccountRegionRepository(client, "account-region", "region-settings")
        val requests = mutableListOf<ScanRequest>()
        fun mirrored(region: String, domain: String) =
            AttributeValue.builder().m(mapOf(region to s(domain))).build()
        every { client.scan(capture(requests)) } returnsMany listOf(
            CompletableFuture.completedFuture(
                ScanResponse.builder()
                    .items(listOf(mapOf("accountUid" to s("acc-1"), "mirroredRegions" to mirrored("us-east-1", "mirror.example"))))
                    .lastEvaluatedKey(mapOf("accountUid" to s("acc-1")))
                    .build()
            ),
            CompletableFuture.completedFuture(
                ScanResponse.builder()
                    .items(listOf(mapOf("accountUid" to s("acc-2"), "mirroredRegions" to mirrored("eu-central-1", "eu-mirror.example"))))
                    .build()
            ),
        )

        runBlocking { repo.findMirroredRegions() } shouldBe mapOf(
            "acc-1" to mapOf("us-east-1" to "mirror.example"),
            "acc-2" to mapOf("eu-central-1" to "eu-mirror.example"),
        )
        requests.map { it.filterExpression() }.distinct() shouldBe listOf("attribute_exists(mirroredRegions)")
        requests[1].exclusiveStartKey() shouldBe mapOf("accountUid" to s("acc-1"))
    }

    "findAccountRegion returns null when there is no row" {
        val client = mockk<DynamoDbAsyncClient>()
        val repo = AccountRegionRepository(client, "account-region", "region-settings")
        every { client.getItem(any<GetItemRequest>()) } returns response(emptyMap())

        runBlocking { repo.findAccountRegion(UUID.randomUUID()) } shouldBe null
    }

    "findAccountRegion returns a row with null region when the region is absent" {
        val client = mockk<DynamoDbAsyncClient>()
        val repo = AccountRegionRepository(client, "account-region", "region-settings")
        val accountUid = UUID.randomUUID()
        every { client.getItem(any<GetItemRequest>()) } returns response(mapOf("updatedAt" to s("2026-01-01")))

        runBlocking { repo.findAccountRegion(accountUid) } shouldBe AccountRegion(accountUid, null)
    }

    "findSettings maps a MinIO region with path-style endpoint" {
        val client = mockk<DynamoDbAsyncClient>()
        val repo = AccountRegionRepository(client, "account-region", "region-settings")
        every { client.getItem(any<GetItemRequest>()) } returns response(
            mapOf(
                "bucket" to s("eu-cases"),
                "endpoint" to s("https://minio.internal:9000"),
                "pathStyleAccess" to AttributeValue.builder().bool(true).build(),
                "signingRegion" to s("us-east-1"),
                "accessKey" to s("AKIA"),
                "secretKey" to s("secret"),
            ),
        )

        val settings = runBlocking { repo.findRegionSettings("eu-central") }!!
        settings.bucket shouldBe "eu-cases"
        settings.endpoint shouldBe "https://minio.internal:9000"
        settings.pathStyleAccess shouldBe true
        settings.isCustomEndpoint shouldBe true
        settings.accessKey shouldBe "AKIA"
    }

    "findSettings of native AWS region has no custom endpoint" {
        val client = mockk<DynamoDbAsyncClient>()
        val repo = AccountRegionRepository(client, "account-region", "region-settings")
        every { client.getItem(any<GetItemRequest>()) } returns response(mapOf("bucket" to s("us-cases")))

        val settings = runBlocking { repo.findRegionSettings("us-east") }!!
        settings.bucket shouldBe "us-cases"
        settings.isCustomEndpoint shouldBe false
        settings.pathStyleAccess shouldBe false
    }
})
