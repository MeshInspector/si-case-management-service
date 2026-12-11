package io.smileinspector.cms.storage.region

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

class S3ClientRegistryTest : StringSpec({

    fun settings(region: String = "eu", accessKey: String = "a") = RegionalStorageSettings(
        region = region,
        bucket = "$region-bucket",
        endpoint = "https://minio.internal:9000",
        pathStyleAccess = true,
        accessKey = accessKey,
        secretKey = "secret",
    )

    "same settings return the same cached client instance" {
        val registry = S3ClientRegistry(30, 50)
        val first = registry.getClients(settings())
        val second = registry.getClients(settings())
        first shouldBe second
    }

    "different regions get distinct clients" {
        val registry = S3ClientRegistry(30, 50)
        val eu = registry.getClients(settings(region = "eu"))
        val us = registry.getClients(settings(region = "us"))
        eu shouldNotBe us
    }

    "changed credentials produce a different client" {
        val registry = S3ClientRegistry(30, 50)
        val original = registry.getClients(settings(accessKey = "old"))
        val rotated = registry.getClients(settings(accessKey = "new"))
        original shouldNotBe rotated
    }
})
