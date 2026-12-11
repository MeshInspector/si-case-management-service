package io.smileinspector.cms.storage.region

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import io.micronaut.context.annotation.Value
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseTag
import io.smileinspector.cms.exceptions.RegionCredentialsNotConfiguredException
import io.smileinspector.cms.exceptions.RegionNotConfiguredException
import io.smileinspector.cms.repository.CaseTagRepository
import jakarta.inject.Singleton
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import java.time.Duration

@Singleton
open class RegionalStorageResolver(
    private val accountRegionRepository: AccountRegionRepository,
    private val caseTagRepository: CaseTagRepository,
    private val s3ClientRegistry: S3ClientRegistry,
    @Value("\${aws.s3.bucket-name}") private val defaultBucket: String,
    @Value("\${aws.s3.region:us-east-1}") private val defaultRegion: String,
    @Value("\${regional-storage.settings-cache.ttl-minutes:1440}") private val settingsCacheTtlMinutes: Long,
    @Value("\${regional-storage.settings-cache.max-size:10000}") private val settingsCacheMaxSize: Long,
) {
    private val regionSettingsCache: Cache<String, RegionalStorageSettings> = newCache()

    open suspend fun forCase(case: Case): RegionalStorage = forRegion(regionOf(case))

    open suspend fun forRegion(region: String?): RegionalStorage =
        getStorageForSettings(if (region == null) defaultSettings() else regionSettings(region))

    open suspend fun regionOf(case: Case): String? =
        caseTagRepository.findByCaseIdAndNameText(case.id, CaseTag.REGION)?.valueText

    private suspend fun regionSettings(region: String): RegionalStorageSettings =
        regionSettingsCache.getIfPresent(region)
            ?: loadRegionSettings(region).also { regionSettingsCache.put(region, it) }

    private suspend fun loadRegionSettings(region: String): RegionalStorageSettings {
        val regionSettings = accountRegionRepository.findRegionSettings(region)
            ?: throw RegionNotConfiguredException("no storage settings for region '$region'")
        // Native AWS regions use the task role, only custom endpoints need their own keys
        if (regionSettings.isCustomEndpoint &&
            (regionSettings.accessKey.isNullOrBlank() || regionSettings.secretKey.isNullOrBlank())
        ) {
            throw RegionCredentialsNotConfiguredException("region '$region' has no credentials configured")
        }
        return regionSettings
    }

    private fun defaultSettings(): RegionalStorageSettings =
        RegionalStorageSettings(
            region = DEFAULT_REGION_KEY,
            bucket = defaultBucket,
            signingRegion = defaultRegion,
        )

    private fun getStorageForSettings(settings: RegionalStorageSettings): RegionalStorage {
        val clients = s3ClientRegistry.getClients(settings)
        return RegionalStorage(settings.bucket, clients.s3Client, clients.s3Presigner, settings.endpoint)
    }

    private fun <K : Any, V : Any> newCache(): Cache<K, V> = Caffeine.newBuilder()
        .expireAfterWrite(Duration.ofMinutes(settingsCacheTtlMinutes))
        .maximumSize(settingsCacheMaxSize)
        .build()

    companion object {
        private const val DEFAULT_REGION_KEY = "__default__"
    }
}

class RegionalStorage(
    val bucket: String,
    val s3Client: S3Client,
    val s3Presigner: S3Presigner,
    val endpoint: String? = null,
)
