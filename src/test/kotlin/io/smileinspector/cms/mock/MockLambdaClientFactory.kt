package io.smileinspector.cms.mock

import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Replaces
import io.micronaut.context.annotation.Primary
import io.micronaut.serde.ObjectMapper
import jakarta.inject.Singleton
import jakarta.inject.Named
import software.amazon.awssdk.core.SdkBytes
import software.amazon.awssdk.services.lambda.LambdaClient
import software.amazon.awssdk.services.lambda.model.InvokeRequest
import software.amazon.awssdk.services.lambda.model.InvokeResponse
import io.smileinspector.cms.dto.ZipFileDownloadRequest
import io.smileinspector.cms.dto.ZipFileDownloadResponse
import io.mockk.every
import io.mockk.mockk
import io.smileinspector.cms.factory.LambdaClientFactory

@Factory
@Replaces(bean = LambdaClient::class, factory = LambdaClientFactory::class)
class MockLambdaClientFactory {

    @Singleton
    @Primary
    @Named("zipFilesLambdaClient")
    fun lambdaClient(objectMapper: ObjectMapper): LambdaClient {
        val client = mockk<LambdaClient>()

        every { client.invoke(any<InvokeRequest>()) } answers {
            val request = firstArg<InvokeRequest>()
            val dto = objectMapper.readValue(request.payload().asByteArray(), ZipFileDownloadRequest::class.java)
            val response = ZipFileDownloadResponse(
                message = "ZIP created",
                key = dto.outputKey
            )
            val payload = objectMapper.writeValueAsString(response)
            InvokeResponse.builder()
                .statusCode(200)
                .payload(SdkBytes.fromUtf8String(payload))
                .build()
        }

        return client
    }
}