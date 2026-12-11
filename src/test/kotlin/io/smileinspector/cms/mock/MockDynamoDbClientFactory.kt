package io.smileinspector.cms.mock

import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Replaces
import jakarta.inject.Singleton
import io.mockk.every
import io.mockk.mockk
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient
import software.amazon.awssdk.services.dynamodb.model.AttributeValue
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest
import software.amazon.awssdk.services.dynamodb.model.PutItemResponse
import software.amazon.awssdk.services.dynamodb.model.ScanRequest
import software.amazon.awssdk.services.dynamodb.model.ScanResponse
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest
import software.amazon.awssdk.services.dynamodb.model.UpdateItemResponse
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

@Factory
class MockDynamoDbClientFactory {

    @Replaces(DynamoDbAsyncClient::class)
    @Singleton
    fun mockDynamoDbClient(): DynamoDbAsyncClient {
        val store: MutableMap<String, MutableMap<String, AttributeValue>> = ConcurrentHashMap()
        val client = mockk<DynamoDbAsyncClient>()

        every { client.putItem(any<PutItemRequest>()) } answers {
            val req = firstArg<PutItemRequest>()
            val item = req.item()
            val id = item["id"]?.s() ?: error("Missing id in PutItemRequest")
            store[id] = item.toMutableMap()
            CompletableFuture.completedFuture(PutItemResponse.builder().build())
        }

        every { client.updateItem(any<UpdateItemRequest>()) } answers {
            val req = firstArg<UpdateItemRequest>()
            val key = req.key()
            val id = key["id"]?.s() ?: error("Missing id in UpdateItemRequest")
            val current = store.computeIfAbsent(id) { ConcurrentHashMap() }

            // SET expression uses placeholder names matching attribute names (":status" -> "status").
            req.expressionAttributeValues().forEach { (placeholder, attr) ->
                current[placeholder.removePrefix(":")] = attr
            }

            CompletableFuture.completedFuture(UpdateItemResponse.builder().build())
        }

        every { client.getItem(any<GetItemRequest>()) } answers {
            val req = firstArg<GetItemRequest>()
            val key = req.key()
            val item: Map<String, AttributeValue>? = when {
                key.containsKey("accountUid") -> mapOf(
                    "defaultRegion" to AttributeValue.builder().s("test-region").build(),
                    "hiddenRegions" to AttributeValue.builder().ss("test-region", "custom-region").build(),
                    "enabledRegions" to AttributeValue.builder().ss("test-region", "custom-region", "public-region").build(),
                )
                key.containsKey("region") -> mapOf(
                    "bucket" to AttributeValue.builder().s("example-case-files").build(),
                    "accessKey" to AttributeValue.builder().s("test-access-key").build(),
                    "secretKey" to AttributeValue.builder().s("test-secret-key").build(),
                )
                key.containsKey("id") -> store[key["id"]!!.s()]
                else -> null
            }
            CompletableFuture.completedFuture(GetItemResponse.builder().item(item).build())
        }

        every { client.scan(any<ScanRequest>()) } returns CompletableFuture.completedFuture(
            ScanResponse.builder()
                .items(listOf(mapOf("region" to AttributeValue.builder().s("public-region").build())))
                .build()
        )

        return client
    }
}
