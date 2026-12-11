package io.smileinspector.cms.storage.region

import io.micronaut.scheduling.annotation.Scheduled
import jakarta.inject.Singleton
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import java.net.URL
import java.util.UUID

@Singleton
open class AccountMirrors(private val accountRegionRepository: AccountRegionRepository) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @Volatile
    private var mirroredRegionsByAccountUid: Map<String, Map<String, String>> = emptyMap()

    open fun mirroredUrl(presignedUrl: URL, bucket: String, region: String, accountUid: UUID?): String {
        val url = presignedUrl.toExternalForm()
        val domain = mirrorDomain(accountUid, region) ?: return url
        return "https://$bucket-s3.$domain" + url.removePrefix("${presignedUrl.protocol}://${presignedUrl.authority}")
    }

    open fun mirrorDomain(accountUid: UUID?, region: String): String? =
        accountUid?.let { mirroredRegionsByAccountUid[it.toString()]?.get(region) }

    @Scheduled(initialDelay = "0s", fixedDelay = "\${regional-storage.mirrors-refresh-interval:5m}")
    open fun refresh() {
        try {
            mirroredRegionsByAccountUid = runBlocking { accountRegionRepository.findMirroredRegions() }
        } catch (e: Exception) {
            logger.error("Failed to load the mirrored regions of accounts", e)
        }
    }
}
