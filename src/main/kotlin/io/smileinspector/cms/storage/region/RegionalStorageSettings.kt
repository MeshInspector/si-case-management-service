package io.smileinspector.cms.storage.region

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider

data class RegionalStorageSettings(
    val region: String,
    val bucket: String,
    val endpoint: String? = null,
    val pathStyleAccess: Boolean = false, // access by uri or path-style: available only for custom S3
    val signingRegion: String = "us-east-1", // custom storage on MinIO uses a region only for SigV4 signing, us-east-1 is by default
    val accessKey: String? = null,
    val secretKey: String? = null,
) {
    val isCustomEndpoint: Boolean get() = !endpoint.isNullOrBlank()

    fun toCredentials(): AwsCredentialsProvider =
        if (!accessKey.isNullOrBlank() && !secretKey.isNullOrBlank()) {
            StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey))
        } else {
            DefaultCredentialsProvider.create()
        }

    override fun toString(): String =
        "RegionalStorageSettings(region=$region, bucket=$bucket, endpoint=$endpoint, " +
            "pathStyleAccess=$pathStyleAccess, signingRegion=$signingRegion, " +
            "accessKey=${accessKey?.let { "***" }}, secretKey=${secretKey?.let { "***" }})"
}
