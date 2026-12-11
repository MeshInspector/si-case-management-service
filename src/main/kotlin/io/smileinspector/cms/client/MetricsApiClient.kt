package io.smileinspector.cms.client

import io.micronaut.http.HttpHeaders
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Header
import io.micronaut.http.annotation.Post
import io.micronaut.http.client.annotation.Client
import io.smileinspector.cms.client.dto.SaveMetricsRequestDto

@Client(id = "metrics-api")
interface MetricsApiClient {
    @Post(value = "/v1/metrics")
    suspend fun saveMetrics(
        @Header(HttpHeaders.AUTHORIZATION) bearer: String?,
        @Body request: SaveMetricsRequestDto,
    )
}
