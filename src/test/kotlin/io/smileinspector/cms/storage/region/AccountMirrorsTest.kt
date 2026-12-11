package io.smileinspector.cms.storage.region

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.mockk
import java.net.URI
import java.util.UUID

class AccountMirrorsTest : StringSpec({

    val mirroredAccount = UUID.randomUUID()
    val presigned = URI(
        "https://example-case-files.s3.amazonaws.com/1234/dir/a%20b.stl?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Signature=abc%2Fdef"
    ).toURL()

    fun mirrors(): AccountMirrors {
        val repo = mockk<AccountRegionRepository>()
        coEvery { repo.findMirroredRegions() } returns mapOf(mirroredAccount.toString() to mapOf("us-east-1" to "mirror.example"))
        return AccountMirrors(repo).also { it.refresh() }
    }

    "routes a link of a mirrored region through the bucket's mirror host, keeping the path and the signature" {
        mirrors().mirroredUrl(presigned, "example-case-files", "us-east-1", mirroredAccount) shouldBe
            "https://example-case-files-s3.mirror.example/1234/dir/a%20b.stl?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Signature=abc%2Fdef"
    }

    "leaves a link unchanged for another region, another account or no account" {
        val mirrors = mirrors()
        mirrors.mirroredUrl(presigned, "example-case-files", "selectel", mirroredAccount) shouldBe presigned.toExternalForm()
        mirrors.mirroredUrl(presigned, "example-case-files", "us-east-1", UUID.randomUUID()) shouldBe presigned.toExternalForm()
        mirrors.mirroredUrl(presigned, "example-case-files", "us-east-1", null) shouldBe presigned.toExternalForm()
    }

    "keeps the last loaded mirrors when a refresh fails" {
        val repo = mockk<AccountRegionRepository>()
        coEvery { repo.findMirroredRegions() } returns mapOf(mirroredAccount.toString() to mapOf("us-east-1" to "mirror.example")) andThenThrows
            RuntimeException("dynamodb is unavailable")
        val mirrors = AccountMirrors(repo)

        mirrors.refresh()
        mirrors.refresh()

        mirrors.mirroredUrl(presigned, "example-case-files", "us-east-1", mirroredAccount) shouldBe
            "https://example-case-files-s3.mirror.example/1234/dir/a%20b.stl?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Signature=abc%2Fdef"
    }
})
