package io.smileinspector.cms.storage

import jakarta.inject.Singleton
import kotlinx.coroutines.future.await
import org.slf4j.LoggerFactory
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient
import software.amazon.awssdk.services.dynamodb.model.AttributeValue
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest

const val ZIP_FILE_JOB_IN_PROGRESS = "INPROGRESS"
const val ZIP_FILE_JOB_COMPLETED = "COMPLETED"
const val ZIP_FILE_JOB_FAILED = "FAILED"

@Singleton
open class ZipFileJobStorage(private val dynamoDbAsyncClient: DynamoDbAsyncClient) {

    private val logger = LoggerFactory.getLogger(this::class.java)
    private val zipDownloadsTableName = "cms-zip-downloads"

    open suspend fun createInProgressJob(jobUid: String): Unit {
        val item = mapOf(
            "id" to AttributeValue.builder().s(jobUid).build(),
            "status" to AttributeValue.builder().s(ZIP_FILE_JOB_IN_PROGRESS).build(),
            "zipFileKey" to AttributeValue.builder().nul(true).build()
        )
        val request = PutItemRequest.builder()
            .tableName(zipDownloadsTableName)
            .item(item)
            .build()
        dynamoDbAsyncClient.putItem(request).await()
    }

    open suspend fun markJobAsCompleted(jobUid: String, zipFileKey: String): Unit =
        updateJob(jobUid, ZIP_FILE_JOB_COMPLETED, mapOf("zipFileKey" to zipFileKey))

    open suspend fun markJobAsFailed(jobUid: String, error: String): Unit =
        updateJob(jobUid, ZIP_FILE_JOB_FAILED, mapOf("error" to error))

    private suspend fun updateJob(jobUid: String, status: String, attrs: Map<String, String>) {
        val names = mutableMapOf("#status" to "status")
        val values = mutableMapOf(":status" to AttributeValue.builder().s(status).build())
        val sets = mutableListOf("#status = :status")
        attrs.forEach { (name, value) ->
            names["#$name"] = name
            values[":$name"] = AttributeValue.builder().s(value).build()
            sets += "#$name = :$name"
        }
        val request = UpdateItemRequest.builder()
            .tableName(zipDownloadsTableName)
            .key(mapOf("id" to AttributeValue.builder().s(jobUid).build()))
            .updateExpression("SET " + sets.joinToString(", "))
            .expressionAttributeNames(names)
            .expressionAttributeValues(values)
            .build()
        dynamoDbAsyncClient.updateItem(request).await()
    }

    open suspend fun getZipDownloadStatus(jobUid: String): ZipFilesJobStatus {
        val keyMap = mapOf(
            "id" to AttributeValue.builder().s(jobUid).build()
        )
        val getRequest = GetItemRequest.builder()
            .tableName(zipDownloadsTableName)
            .key(keyMap)
            .build()

        val getResponse = dynamoDbAsyncClient.getItem(getRequest).await()
        val item = getResponse.item()
        if (item == null || item.isEmpty()) {
            logger.debug("Zip job status not found in DynamoDB: jobUid=$jobUid")
            return ZipFilesJobStatus(jobUid = jobUid, status = "NOT_FOUND")
        }

        val status = item["status"]?.s() ?: "UNKNOWN"
        val zipAttr = item["zipFileKey"]
        val zipFileKey = if (zipAttr != null && (zipAttr.nul() == null || zipAttr.nul() == false)) zipAttr.s() else null
        val error = item["error"]?.s()
        return ZipFilesJobStatus(jobUid, status, zipFileKey, error)
    }
}

data class ZipFilesJobStatus(
    val jobUid: String,
    val status: String,
    val zipFileKey: String? = null,
    val error: String? = null
)
