package io.smileinspector.cms.client

import io.micronaut.http.HttpHeaders
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Header
import io.micronaut.http.annotation.Post
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.ResponseClosedException
import io.micronaut.retry.annotation.Retryable
import io.smileinspector.cms.client.dto.PerformOperationRequestDto
import io.smileinspector.cms.client.dto.PerformOperationResponseDto

@Client(id = "billing-api")
interface BillingApiClient {
    @Post(value = "/v1/billing/usage")
    @Retryable(
        attempts = "3",
        delay = "200ms",
        includes = [ResponseClosedException::class],
    )
    suspend fun performOperation(
        @Header(HttpHeaders.AUTHORIZATION) bearer: String?,
        @Body request: PerformOperationRequestDto,
    ): PerformOperationResponseDto
}
