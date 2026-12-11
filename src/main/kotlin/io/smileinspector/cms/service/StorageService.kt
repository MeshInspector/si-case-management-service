package io.smileinspector.cms.service

import io.micronaut.context.annotation.Value
import io.smileinspector.cms.dto.UploadUrlDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.storage.region.AccountMirrors
import io.smileinspector.cms.storage.region.RegionalStorage
import io.smileinspector.cms.storage.region.RegionalStorageResolver
import io.smileinspector.cms.util.withIoAndMdc
import jakarta.inject.Singleton
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.s3.model.CopyObjectRequest
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest
import software.amazon.awssdk.services.s3.model.GetObjectRequest
import software.amazon.awssdk.services.s3.model.NoSuchKeyException
import software.amazon.awssdk.services.s3.model.ObjectIdentifier
import software.amazon.awssdk.services.s3.model.PutObjectRequest
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import java.time.Duration
import java.util.Base64

private const val BUFFER_SIZE = 8192

private const val CHECKSUM_ALGORITHM = "SHA-256"

private const val MAX_S3_CHUNK_OPERATIONS = 1000

@Singleton
open class StorageService(
    private val regionalStorageResolver: RegionalStorageResolver,
    private val accountMirrors: AccountMirrors,
    @Value("\${regional-storage.default-region:us-east-1}") private val defaultRegion: String,
) {
    open suspend fun regionOf(case: Case): String? = regionalStorageResolver.regionOf(case)

    open suspend fun ping(): Unit = withIoAndMdc {
        val storage = regionalStorageResolver.forRegion(null)
        storage.s3Client.headBucket { it.bucket(storage.bucket) }
    }

    open suspend fun makeUploadUrl(case: Case, key: String, skipMirror: Boolean = false): UploadUrlDto = withIoAndMdc {
        val region = regionOf(case)
        val storage = regionalStorageResolver.forRegion(region)
        val expiresInSeconds = 15 * 60
        val uploadRequest = PutObjectRequest.builder()
            .bucket(storage.bucket)
            .key(key)
            .build()
        val presignRequest = PutObjectPresignRequest.builder()
            .signatureDuration(Duration.ofSeconds(expiresInSeconds.toLong()))
            .putObjectRequest(uploadRequest)
            .build()
        val presignedRequest = storage.s3Presigner.presignPutObject(presignRequest)

        val url = linkTo(presignedRequest.url(), storage, region, case, skipMirror)
        return@withIoAndMdc UploadUrlDto(key, url, expiresInSeconds)
    }

    open suspend fun makeDownloadUrl(case: Case, key: String, skipMirror: Boolean = false): UploadUrlDto = withIoAndMdc {
        val region = regionOf(case)
        val storage = regionalStorageResolver.forRegion(region)
        val expiresInSeconds = 15 * 60
        val downloadRequest = GetObjectRequest.builder()
            .bucket(storage.bucket)
            .key(key)
            .build()
        val presignRequest = GetObjectPresignRequest.builder()
            .signatureDuration(Duration.ofSeconds(expiresInSeconds.toLong()))
            .getObjectRequest(downloadRequest)
            .build()
        val presignedRequest = storage.s3Presigner.presignGetObject(presignRequest)

        val url = linkTo(presignedRequest.url(), storage, region, case, skipMirror)
        return@withIoAndMdc UploadUrlDto(key, url, expiresInSeconds)
    }

    private fun linkTo(presignedUrl: URL, storage: RegionalStorage, region: String?, case: Case, skipMirror: Boolean): String =
        if (skipMirror) {
            presignedUrl.toExternalForm()
        } else {
            accountMirrors.mirroredUrl(presignedUrl, storage.bucket, region ?: defaultRegion, case.accountUid)
        }

    open suspend fun getFileInfo(case: Case, key: String): FileInfo = withIoAndMdc {
        getFileInputStream(case, key).use { input ->
            val digest = MessageDigest.getInstance(CHECKSUM_ALGORITHM)
            val buffer = ByteArray(BUFFER_SIZE)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
                total += read
            }

            val checksum = Base64.getEncoder().encodeToString(digest.digest())
            return@withIoAndMdc FileInfo(total, checksum)
        }
    }

    open suspend fun getFileInputStream(case: Case, key: String): InputStream = withIoAndMdc {
        val storage = regionalStorageResolver.forCase(case)
        val getObjectRequest = GetObjectRequest.builder()
            .bucket(storage.bucket)
            .key(key)
            .build()
        val responseInputStream = storage.s3Client.getObject(getObjectRequest)
        return@withIoAndMdc responseInputStream
    }

    open suspend fun readFileOrNull(case: Case, key: String): ByteArray? = withIoAndMdc {
        val storage = regionalStorageResolver.forCase(case)
        val getObjectRequest = GetObjectRequest.builder()
            .bucket(storage.bucket)
            .key(key)
            .build()
        try {
            storage.s3Client.getObjectAsBytes(getObjectRequest).asByteArray()
        } catch (_: NoSuchKeyException) {
            null
        }
    }

    open suspend fun deleteFile(case: Case, key: String): Unit = withIoAndMdc {
        val storage = regionalStorageResolver.forCase(case)
        val deleteRequest = DeleteObjectRequest.builder()
            .bucket(storage.bucket)
            .key(key)
            .build()

        storage.s3Client.deleteObject(deleteRequest)
    }

    open suspend fun deleteFiles(region: String?, keys: List<String>) = withIoAndMdc {
        if (keys.isEmpty()) return@withIoAndMdc
        val storage = regionalStorageResolver.forRegion(region)
        val chunks = keys.chunked(MAX_S3_CHUNK_OPERATIONS)
        for (chunk in chunks) {
            val identifiers = chunk.map { ObjectIdentifier.builder().key(it).build() }
            val request = DeleteObjectsRequest.builder()
                .bucket(storage.bucket)
                .delete { it.objects(identifiers) }
                .build()
            storage.s3Client.deleteObjects(request)
        }
    }

    open suspend fun copyFile(
        sourceCase: Case,
        sourceKey: String,
        targetCase: Case,
        destinationKey: String,
    ): Unit = copyFile(regionOf(sourceCase), sourceKey, regionOf(targetCase), destinationKey)

    open suspend fun isSameStore(sourceRegion: String?, targetRegion: String?): Boolean =
        regionalStorageResolver.forRegion(sourceRegion).sharesStoreWith(regionalStorageResolver.forRegion(targetRegion))

    open suspend fun copyFile(
        sourceRegion: String?,
        sourceKey: String,
        targetRegion: String?,
        destinationKey: String,
    ): Unit = withIoAndMdc {
        val sourceStorage = regionalStorageResolver.forRegion(sourceRegion)
        val targetStorage = regionalStorageResolver.forRegion(targetRegion)

        if (sourceStorage.sharesStoreWith(targetStorage)) {
            val copyRequest = CopyObjectRequest.builder()
                .sourceBucket(sourceStorage.bucket)
                .sourceKey(sourceKey)
                .destinationBucket(targetStorage.bucket)
                .destinationKey(destinationKey)
                .build()
            sourceStorage.s3Client.copyObject(copyRequest)
        } else {
            val getRequest = GetObjectRequest.builder()
                .bucket(sourceStorage.bucket)
                .key(sourceKey)
                .build()
            sourceStorage.s3Client.getObject(getRequest).use { input ->
                val contentLength = input.response().contentLength()
                val putRequest = PutObjectRequest.builder()
                    .bucket(targetStorage.bucket)
                    .key(destinationKey)
                    .build()
                targetStorage.s3Client.putObject(putRequest, RequestBody.fromInputStream(input, contentLength))
            }
        }
    }
}

private fun RegionalStorage.sharesStoreWith(other: RegionalStorage): Boolean =
    bucket == other.bucket && endpoint.orEmpty() == other.endpoint.orEmpty()

open class FileInfo(val fileSize: Long, val checksum: String)
