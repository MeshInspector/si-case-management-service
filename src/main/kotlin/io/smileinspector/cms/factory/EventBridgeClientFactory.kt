package io.smileinspector.cms.factory

import io.micronaut.context.annotation.Factory
import jakarta.inject.Singleton
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration
import software.amazon.awssdk.http.apache.ApacheHttpClient
import software.amazon.awssdk.services.eventbridge.EventBridgeClient
import java.time.Duration

@Factory
class EventBridgeClientFactory {

    @Singleton
    fun eventBridgeClient(): EventBridgeClient =
        EventBridgeClient.builder()
            .httpClientBuilder(
                ApacheHttpClient.builder()
                    .connectionTimeout(Duration.ofSeconds(2))
                    .socketTimeout(Duration.ofSeconds(2))
            )
            .overrideConfiguration(
                ClientOverrideConfiguration.builder()
                    .apiCallAttemptTimeout(Duration.ofSeconds(2))
                    .apiCallTimeout(Duration.ofSeconds(5))
                    .build()
            )
            .build()
}
