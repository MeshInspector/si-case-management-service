package io.smileinspector.cms.mock

import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Replaces
import io.smileinspector.cms.client.BillingApiClient
import io.smileinspector.cms.client.dto.PerformOperationRequestDto
import io.smileinspector.cms.client.dto.PerformOperationResponseDto
import jakarta.inject.Singleton
import java.math.BigDecimal
import java.util.concurrent.CopyOnWriteArrayList

@Factory
class MockBillingApiClientFactory {

    @Replaces(BillingApiClient::class)
    @Singleton
    fun mockBillingApiClient(): BillingApiClient = MockBillingApiClient()
}

class MockBillingApiClient : BillingApiClient {
    val capturedRequests: MutableList<PerformOperationRequestDto> = CopyOnWriteArrayList()
    var nextResponse: PerformOperationResponseDto = PerformOperationResponseDto(
        chargedCredits = BigDecimal("1.00"),
        balanceAfter = BigDecimal("99.00"),
    )
    var nextResponses: List<PerformOperationResponseDto> = emptyList()
    var failure: Throwable? = null

    override suspend fun performOperation(bearer: String?, request: PerformOperationRequestDto): PerformOperationResponseDto {
        val index = capturedRequests.size
        capturedRequests.add(request)
        failure?.let { throw it }
        return nextResponses.getOrNull(index) ?: nextResponse
    }

    fun reset() {
        capturedRequests.clear()
        nextResponse = PerformOperationResponseDto(
            chargedCredits = BigDecimal("1.00"),
            balanceAfter = BigDecimal("99.00"),
        )
        nextResponses = emptyList()
        failure = null
    }
}
