package io.smileinspector.cms.service

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.nulls.shouldBeNull
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.storage.region.AccountMirrors
import io.smileinspector.cms.storage.region.RegionalStorage
import io.smileinspector.cms.storage.region.RegionalStorageResolver
import software.amazon.awssdk.core.ResponseBytes
import software.amazon.awssdk.core.ResponseInputStream
import software.amazon.awssdk.http.AbortableInputStream
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.GetObjectRequest
import software.amazon.awssdk.services.s3.model.GetObjectResponse
import software.amazon.awssdk.services.s3.model.NoSuchKeyException
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest
import java.io.ByteArrayInputStream
import java.net.URI
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

class StorageServiceTest : DescribeSpec({
    val s3 = mockk<S3Client>()
    val presigner = mockk<S3Presigner>()
    val resolver = mockk<RegionalStorageResolver>()
    val service = StorageService(resolver, mockk(), "us-east-1")
    val case = Case(id = 1, code = "CASE-1", patientFirstName = "p", patientLastName = "p", accountUid = UUID.randomUUID())

    coEvery { resolver.forCase(case) } returns RegionalStorage("bucket", s3, presigner)

    fun responseInputStream(bytes: ByteArray): ResponseInputStream<GetObjectResponse> {
        val resp = GetObjectResponse.builder().build()
        val ais = AbortableInputStream.create(ByteArrayInputStream(bytes))
        return ResponseInputStream(resp, ais)
    }

    fun checksum(bytes: ByteArray): String = Base64.getEncoder().encodeToString(
        MessageDigest.getInstance("SHA-256").digest(bytes)
    )

    describe("StorageService.getFileInfo") {
        it("returns size and checksum") {
            val bytes = "hello world".toByteArray()
            every { s3.getObject(any<GetObjectRequest>()) } returns responseInputStream(bytes)
            val info = service.getFileInfo(case, "k")
            info.fileSize shouldBe bytes.size.toLong()
            info.checksum shouldBe checksum(bytes)
        }

        it("handles empty stream") {
            val bytes = ByteArray(0)
            every { s3.getObject(any<GetObjectRequest>()) } returns responseInputStream(bytes)
            val info = service.getFileInfo(case, "k2")
            info.fileSize shouldBe 0
            info.checksum shouldBe checksum(bytes)
        }
    }

    describe("StorageService.readFileOrNull") {
        it("returns the object content") {
            val bytes = "{}".toByteArray()
            every { s3.getObjectAsBytes(any<GetObjectRequest>()) } returns
                ResponseBytes.fromByteArray(GetObjectResponse.builder().build(), bytes)
            service.readFileOrNull(case, "present") shouldBe bytes
        }

        it("returns null when the object does not exist") {
            every { s3.getObjectAsBytes(any<GetObjectRequest>()) } throws NoSuchKeyException.builder().build()
            service.readFileOrNull(case, "missing").shouldBeNull()
        }
    }

    describe("StorageService.isSameStore") {
        it("treats two regions with the same bucket and endpoint as one store even with different clients") {
            coEvery { resolver.forRegion("a") } returns RegionalStorage("shared", mockk(), mockk())
            coEvery { resolver.forRegion("b") } returns RegionalStorage("shared", mockk(), mockk())
            coEvery { resolver.forRegion("c") } returns RegionalStorage("shared", mockk(), mockk(), "https://minio.example")
            coEvery { resolver.forRegion("d") } returns RegionalStorage("other", mockk(), mockk())

            service.isSameStore("a", "b") shouldBe true
            service.isSameStore("a", "c") shouldBe false
            service.isSameStore("a", "d") shouldBe false
        }
    }

    describe("presigned urls of a mirrored account") {
        val presigned = URI("https://example-case-files.s3.amazonaws.com/CASE-1/k?X-Amz-Signature=abc").toURL()
        val mirrored = "https://example-case-files-s3.mirror.example/CASE-1/k?X-Amz-Signature=abc"
        val mirrors = mockk<AccountMirrors>()
        val mirroredService = StorageService(resolver, mirrors, "us-east-1")

        coEvery { resolver.regionOf(case) } returns null
        coEvery { resolver.forRegion(null) } returns RegionalStorage("example-case-files", s3, presigner)
        every { presigner.presignPutObject(any<PutObjectPresignRequest>()) } returns
            mockk<PresignedPutObjectRequest> { every { url() } returns presigned }
        every { presigner.presignGetObject(any<GetObjectPresignRequest>()) } returns
            mockk<PresignedGetObjectRequest> { every { url() } returns presigned }
        every { mirrors.mirroredUrl(presigned, "example-case-files", "us-east-1", case.accountUid) } returns mirrored

        it("go through the mirror by default") {
            mirroredService.makeUploadUrl(case, "k").url shouldBe mirrored
            mirroredService.makeDownloadUrl(case, "k").url shouldBe mirrored
        }

        it("go straight to the bucket when asked to skip the mirror") {
            mirroredService.makeUploadUrl(case, "k", skipMirror = true).url shouldBe presigned.toExternalForm()
            mirroredService.makeDownloadUrl(case, "k", skipMirror = true).url shouldBe presigned.toExternalForm()
        }
    }
})
