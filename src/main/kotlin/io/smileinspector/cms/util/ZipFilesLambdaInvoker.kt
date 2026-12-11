package io.smileinspector.cms.util

import io.micronaut.context.annotation.Value
import io.micronaut.serde.ObjectMapper
import io.smileinspector.cms.dto.ZipFileDownloadRequest
import io.smileinspector.cms.dto.ZipFileDownloadResponse
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import software.amazon.awssdk.core.SdkBytes
import software.amazon.awssdk.services.lambda.LambdaClient
import software.amazon.awssdk.services.lambda.model.InvokeRequest

@Singleton
class ZipFilesLambdaInvoker(
    private val objectMapper: ObjectMapper,
    @Named("zipFilesLambdaClient")
    private val lambdaClient: LambdaClient,
    @Value("\${aws.lambda.zip-files-function-name}")
    private val zipLambdaFunctionName: String,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    suspend fun invokeZipFilesLambda(requestDto: ZipFileDownloadRequest): ZipFileDownloadResponse = withIoAndMdc {
        logger.info("Invoking zip files lambda: {}", requestDto)
        val payloadBytes = objectMapper.writeValueAsBytes(requestDto)
        val invokeRequest = InvokeRequest.builder()
            .functionName(zipLambdaFunctionName)
            .payload(SdkBytes.fromByteArray(payloadBytes))
            .build()

        val response = lambdaClient.invoke(invokeRequest)

        if (response.functionError() != null) {
            val errPayload = response.payload()?.asUtf8String() ?: ""
            logger.error("Lambda {} returned function error: {} payload={}", zipLambdaFunctionName, response.functionError(), errPayload)
            throw IllegalStateException("Lambda invocation failed: ${response.functionError()} $errPayload")
        }

        val raw = response.payload().asByteArray()

        if (raw.isEmpty()) {
            logger.error("Empty response payload from lambda {}", zipLambdaFunctionName)
            throw IllegalStateException("Empty response from lambda: $zipLambdaFunctionName")
        }

        return@withIoAndMdc objectMapper.readValue(raw, ZipFileDownloadResponse::class.java)
    }
}
