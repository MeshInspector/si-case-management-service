package io.smileinspector.cms.mock

import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Replaces
import io.smileinspector.cms.client.MetricsApiClient
import io.smileinspector.cms.client.dto.SaveMetricsRequestDto
import jakarta.inject.Singleton
import java.util.concurrent.CopyOnWriteArrayList

@Factory
class MockMetricsApiClientFactory {

    @Replaces(MetricsApiClient::class)
    @Singleton
    fun mockMetricsApiClient(): MetricsApiClient = MockMetricsApiClient()
}

class MockMetricsApiClient : MetricsApiClient {
    val capturedRequests: MutableList<SaveMetricsRequestDto> = CopyOnWriteArrayList()
    var failure: Throwable? = null

    override suspend fun saveMetrics(bearer: String?, request: SaveMetricsRequestDto) {
        capturedRequests.add(request)
        failure?.let { throw it }
    }

    fun reset() {
        capturedRequests.clear()
        failure = null
    }
}
