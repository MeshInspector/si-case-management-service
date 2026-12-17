package io.smileinspector.cms.event

import io.micronaut.context.annotation.Value
import io.micronaut.json.JsonMapper
import io.micronaut.transaction.annotation.TransactionalEventListener
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import software.amazon.awssdk.services.eventbridge.EventBridgeClient
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequestEntry

@Singleton
open class EventBridgeDomainEventSender(
    private val eventBridgeClient: EventBridgeClient,
    private val jsonMapper: JsonMapper,
    @Value("\${domain-events.bus-name}") private val busName: String,
    @Value("\${domain-events.source}") private val source: String,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @TransactionalEventListener
    open fun onDomainEvent(event: DomainEvent) {
        try {
            val response = eventBridgeClient.putEvents { it.entries(toEntry(event)) }
            val entry = response.entries().first()
            if (response.failedEntryCount() > 0) {
                logger.error("Failed to publish ${event.detailType} event ${event.eventId}: ${entry.errorCode()} ${entry.errorMessage()}")
            } else {
                logger.info(
                    "Published ${event.detailType} event ${event.eventId} of case ${event.data.caseCode} " +
                        "for account ${event.accountUid}, EventBridge id ${entry.eventId()}"
                )
            }
        } catch (e: Exception) {
            logger.error("Failed to publish ${event.detailType} event ${event.eventId}", e)
        }
    }

    private fun toEntry(event: DomainEvent): PutEventsRequestEntry {
        val detail = DomainEventDetail(
            eventId = event.eventId,
            accountUid = event.accountUid,
            version = event.version,
            data = jsonMapper.writeValueToTree(event.data),
        )
        return PutEventsRequestEntry.builder()
            .eventBusName(busName)
            .source(source)
            .detailType(event.detailType)
            .detail(jsonMapper.writeValueAsString(detail))
            .build()
    }
}
