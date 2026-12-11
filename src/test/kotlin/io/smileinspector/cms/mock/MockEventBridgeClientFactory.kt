package io.smileinspector.cms.mock

import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Replaces
import io.smileinspector.cms.factory.EventBridgeClientFactory
import jakarta.inject.Singleton
import software.amazon.awssdk.services.eventbridge.EventBridgeClient
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequest
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequestEntry
import software.amazon.awssdk.services.eventbridge.model.PutEventsResponse
import software.amazon.awssdk.services.eventbridge.model.PutEventsResultEntry
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

class RecordingEventBridgeClient : EventBridgeClient {
    val entries = CopyOnWriteArrayList<PutEventsRequestEntry>()

    override fun putEvents(request: PutEventsRequest): PutEventsResponse {
        entries.addAll(request.entries())
        return PutEventsResponse.builder()
            .failedEntryCount(0)
            .entries(request.entries().map { PutEventsResultEntry.builder().eventId(UUID.randomUUID().toString()).build() })
            .build()
    }

    override fun serviceName(): String = EventBridgeClient.SERVICE_NAME

    override fun close() {}
}

@Factory
class MockEventBridgeClientFactory {

    @Singleton
    @Replaces(bean = EventBridgeClient::class, factory = EventBridgeClientFactory::class)
    fun recordingEventBridgeClient(): RecordingEventBridgeClient = RecordingEventBridgeClient()
}
