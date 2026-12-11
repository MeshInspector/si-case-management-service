package io.smileinspector.cms.storage.region

import io.micronaut.context.annotation.Value
import io.smileinspector.cms.exceptions.RegionNotConfiguredException
import jakarta.inject.Singleton
import kotlinx.coroutines.future.await
import org.slf4j.LoggerFactory
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient
import software.amazon.awssdk.services.dynamodb.model.AttributeValue
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest
import software.amazon.awssdk.services.dynamodb.model.ScanRequest
import java.util.UUID

data class AccountRegion(
    val accountUid: UUID,
    val defaultRegion: String?,
    val hiddenRegions: Set<String> = emptySet(),
    val enabledRegions: Set<String> = emptySet(),
    val appDomain: String? = null,
    val viewerDomain: String? = null,
    val patientViewerDomain: String? = null,
    val embeddedViewerDomain: String? = null,
)

@Singleton
open class AccountRegionRepository(
    private val dynamoDbAsyncClient: DynamoDbAsyncClient,
    @Value("\${regional-storage.account-region-table:account-region}")
    private val accountRegionTable: String,
    @Value("\${regional-storage.region-settings-table:region-settings}")
    private val regionSettingsTable: String,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    open suspend fun findAccountRegion(accountUid: UUID): AccountRegion? {
        val request = GetItemRequest.builder()
            .tableName(accountRegionTable)
            .key(mapOf("accountUid" to AttributeValue.builder().s(accountUid.toString()).build()))
            .build()

        val item = dynamoDbAsyncClient.getItem(request).await().item()
        if (item.isNullOrEmpty()) {
            logger.debug("No region mapping for accountUid={}", accountUid)
            return null
        }
        return AccountRegion(
            accountUid = accountUid,
            defaultRegion = item["defaultRegion"]?.s(),
            hiddenRegions = item["hiddenRegions"]?.ss()?.toSet().orEmpty(),
            enabledRegions = item["enabledRegions"]?.ss()?.toSet().orEmpty(),
            appDomain = item["appDomain"]?.s()?.trim()?.takeIf { it.isNotEmpty() },
            viewerDomain = item["viewerDomain"]?.s()?.trim()?.takeIf { it.isNotEmpty() },
            patientViewerDomain = item["patientViewerDomain"]?.s()?.trim()?.takeIf { it.isNotEmpty() },
            embeddedViewerDomain = item["embeddedViewerDomain"]?.s()?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    open suspend fun findMirroredRegions(): Map<String, Map<String, String>> {
        val mirroredRegions = mutableMapOf<String, Map<String, String>>()
        var startKey: Map<String, AttributeValue>? = null
        do {
            val request = ScanRequest.builder()
                .tableName(accountRegionTable)
                .filterExpression("attribute_exists(mirroredRegions)")
                .exclusiveStartKey(startKey)
                .build()
            val response = dynamoDbAsyncClient.scan(request).await()
            response.items().forEach { item ->
                val accountUid = item["accountUid"]?.s() ?: return@forEach
                mirroredRegions[accountUid] = item["mirroredRegions"]?.m().orEmpty()
                    .mapNotNull { (region, domain) -> domain.s()?.let { region to it } }
                    .toMap()
            }
            startKey = response.lastEvaluatedKey().takeIf { it.isNotEmpty() }
        } while (startKey != null)
        return mirroredRegions
    }

    open suspend fun findPublicRegions(): Set<String> {
        val request = ScanRequest.builder()
            .tableName(regionSettingsTable)
            .filterExpression("isPublic = :isPublic")
            .expressionAttributeValues(mapOf(":isPublic" to AttributeValue.builder().bool(true).build()))
            .projectionExpression("#region")
            .expressionAttributeNames(mapOf("#region" to "region"))
            .build()

        // region-settings has only a few rows, so one Scan call (max 1 MB) returns all of them
        return dynamoDbAsyncClient.scan(request).await().items().mapNotNull { it["region"]?.s() }.toSet()
    }

    open suspend fun findRegionSettings(region: String): RegionalStorageSettings? {
        val request = GetItemRequest.builder()
            .tableName(regionSettingsTable)
            .key(mapOf("region" to AttributeValue.builder().s(region).build()))
            .build()

        val item = dynamoDbAsyncClient.getItem(request).await().item()
        if (item.isNullOrEmpty()) {
            logger.warn("No settings for region={}", region)
            return null
        }

        val bucket = item["bucket"]?.s()
            ?: throw RegionNotConfiguredException("region '$region' has no bucket configured")

        return RegionalStorageSettings(
            region = region,
            bucket = bucket,
            endpoint = item["endpoint"]?.s(),
            pathStyleAccess = item["pathStyleAccess"]?.bool() ?: false,
            // custom storage on MinIO uses a region only for SigV4 signing, us-east-1 is by default
            signingRegion = item["signingRegion"]?.s() ?: "us-east-1",
            accessKey = item["accessKey"]?.s(),
            secretKey = item["secretKey"]?.s(),
        )
    }
}
