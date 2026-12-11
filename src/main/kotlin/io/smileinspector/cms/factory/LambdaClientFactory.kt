package io.smileinspector.cms.factory

import io.micronaut.context.annotation.Factory
import jakarta.inject.Singleton
import jakarta.inject.Named
import org.slf4j.LoggerFactory
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration
import software.amazon.awssdk.http.apache.ApacheHttpClient
import software.amazon.awssdk.retries.StandardRetryStrategy
import software.amazon.awssdk.services.lambda.LambdaClient
import java.time.Duration

@Factory
class LambdaClientFactory {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @Singleton
    @Named("zipFilesLambdaClient")
    fun lambdaClient(): LambdaClient {
        logger.info("Creating custom LambdaClient with 10m socketTimeout and maxAttempts=2")
        return LambdaClient.builder()
            .httpClientBuilder(
                ApacheHttpClient.builder()
                    .connectionTimeout(Duration.ofSeconds(10))
                    .socketTimeout(Duration.ofMinutes(10))
            )
            .overrideConfiguration(
                ClientOverrideConfiguration.builder()
                    .apiCallAttemptTimeout(Duration.ofMinutes(10))
                    .apiCallTimeout(Duration.ofMinutes(10))
                    .retryStrategy(
                        StandardRetryStrategy.builder()
                            .maxAttempts(2)
                            .build()
                    )
                    .build()
            )
            .build()
    }
}
