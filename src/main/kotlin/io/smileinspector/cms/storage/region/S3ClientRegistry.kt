package io.smileinspector.cms.storage.region

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.RemovalCause
import io.micronaut.context.annotation.Value
import jakarta.annotation.PreDestroy
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import software.amazon.awssdk.http.apache.ApacheHttpClient
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.S3Configuration
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import java.net.URI
import java.time.Duration

@Singleton
open class S3ClientRegistry(
    @Value("\${regional-storage.client-cache.ttl-minutes:30}")
    private val ttlMinutes: Long,
    @Value("\${regional-storage.client-cache.max-connections-per-client:50}")
    private val maxConnectionsPerClient: Int,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    private val cache: Cache<RegionalStorageSettings, RegionalClient> = Caffeine.newBuilder()
        .expireAfterWrite(Duration.ofMinutes(ttlMinutes))
        .executor { it.run() }
        .removalListener<RegionalStorageSettings, RegionalClient> { settings, clients, cause: RemovalCause ->
            logger.debug("Closing S3 clients for region={} (cause={})", settings?.region, cause)
            clients?.close()
        }
        .build()

    open fun getClients(settings: RegionalStorageSettings): RegionalClient = cache.get(settings) { build(it) }

    private fun build(settings: RegionalStorageSettings): RegionalClient {
        logger.info(
            "Building S3 client for region={} (customEndpoint={}, pathStyle={})",
            settings.region, settings.isCustomEndpoint, settings.pathStyleAccess,
        )
        val credentials = settings.toCredentials()
        val serviceConfig = S3Configuration.builder()
            .pathStyleAccessEnabled(settings.pathStyleAccess)
            .build()
        val endpoint = settings.endpoint?.takeIf { it.isNotBlank() }?.let { URI.create(it) }

        val s3Client = S3Client.builder()
            .region(Region.of(settings.signingRegion))
            .credentialsProvider(credentials)
            .serviceConfiguration(serviceConfig)
            .httpClientBuilder(ApacheHttpClient.builder().maxConnections(maxConnectionsPerClient))
            .apply { if (endpoint != null) endpointOverride(endpoint) }
            .build()

        val presigner = S3Presigner.builder()
            .region(Region.of(settings.signingRegion))
            .credentialsProvider(credentials)
            .serviceConfiguration(serviceConfig)
            .apply { if (endpoint != null) endpointOverride(endpoint) }
            .build()

        return RegionalClient(s3Client, presigner)
    }

    @PreDestroy
    open fun shutdown() {
        cache.invalidateAll()
        cache.cleanUp()
    }
}

class RegionalClient(
    val s3Client: S3Client,
    val s3Presigner: S3Presigner,
) : AutoCloseable {
    private val logger = LoggerFactory.getLogger(this::class.java)

    override fun close() {
        runCatching { s3Client.close() }.onFailure { logger.warn("Failed to close S3 client", it) }
        runCatching { s3Presigner.close() }.onFailure { logger.warn("Failed to close S3 presigner", it) }
    }
}
