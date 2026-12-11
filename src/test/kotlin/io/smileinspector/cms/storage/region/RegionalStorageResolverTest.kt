package io.smileinspector.cms.storage.region

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseTag
import io.smileinspector.cms.exceptions.RegionCredentialsNotConfiguredException
import io.smileinspector.cms.exceptions.RegionNotConfiguredException
import io.smileinspector.cms.repository.CaseTagRepository
import kotlinx.coroutines.runBlocking
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import java.util.UUID

class RegionalStorageResolverTest : StringSpec({

    fun clients() = RegionalClient(mockk<S3Client>(), mockk<S3Presigner>())

    fun resolver(
        repo: AccountRegionRepository,
        registry: S3ClientRegistry,
        caseTagRepository: CaseTagRepository = mockk(),
    ) = RegionalStorageResolver(repo, caseTagRepository, registry, "default-bucket", "us-east-1", 1, 10000)

    fun case(id: Long) =
        Case(id = id, code = "CASE-$id", patientFirstName = "p", patientLastName = "p", accountUid = UUID.randomUUID())

    fun regionTag(caseId: Long, region: String) =
        CaseTag(caseId = caseId, nameText = CaseTag.REGION, valueText = region, createdByUid = UUID.randomUUID())

    "forRegion uses the task role for a native region without credentials" {
        val repo = mockk<AccountRegionRepository>()
        val registry = mockk<S3ClientRegistry>()
        val settings = RegionalStorageSettings(region = "eu-central-1", bucket = "eu-bucket", signingRegion = "eu-central-1")
        coEvery { repo.findRegionSettings("eu-central-1") } returns settings
        every { registry.getClients(settings) } returns clients()

        runBlocking { resolver(repo, registry).forRegion("eu-central-1") }.bucket shouldBe "eu-bucket"
    }

    "forRegion uses the default storage when there is no region" {
        val registry = mockk<S3ClientRegistry>()
        every { registry.getClients(any()) } returns clients()

        runBlocking { resolver(mockk(), registry).forRegion(null) }.bucket shouldBe "default-bucket"
    }

    "forRegion throws when the region has no settings" {
        val repo = mockk<AccountRegionRepository>()
        coEvery { repo.findRegionSettings("ghost") } returns null

        shouldThrow<RegionNotConfiguredException> {
            runBlocking { resolver(repo, mockk()).forRegion("ghost") }
        }
    }

    "forRegion throws when a custom endpoint region has no credentials" {
        val repo = mockk<AccountRegionRepository>()
        coEvery { repo.findRegionSettings("ru") } returns
            RegionalStorageSettings(region = "ru", bucket = "ru-bucket", endpoint = "https://storage.yandexcloud.net")

        shouldThrow<RegionCredentialsNotConfiguredException> {
            runBlocking { resolver(repo, mockk()).forRegion("ru") }
        }
    }

    "forCase reads the case region tag every time and caches the settings" {
        val repo = mockk<AccountRegionRepository>()
        val registry = mockk<S3ClientRegistry>()
        val caseTags = mockk<CaseTagRepository>()
        val settings = RegionalStorageSettings(region = "eu-central-1", bucket = "eu-bucket", signingRegion = "eu-central-1")
        coEvery { caseTags.findByCaseIdAndNameText(1, CaseTag.REGION) } returns regionTag(1, "eu-central-1")
        coEvery { repo.findRegionSettings("eu-central-1") } returns settings
        every { registry.getClients(settings) } returns clients()

        val resolver = resolver(repo, registry, caseTags)
        runBlocking {
            resolver.forCase(case(1)).bucket shouldBe "eu-bucket"
            resolver.forCase(case(1))
        }

        coVerify(exactly = 2) { caseTags.findByCaseIdAndNameText(1, CaseTag.REGION) }
        coVerify(exactly = 1) { repo.findRegionSettings("eu-central-1") }
    }

    "forCase uses the default storage for a case without a region tag" {
        val registry = mockk<S3ClientRegistry>()
        val caseTags = mockk<CaseTagRepository>()
        coEvery { caseTags.findByCaseIdAndNameText(2, CaseTag.REGION) } returns null
        every { registry.getClients(any()) } returns clients()

        runBlocking { resolver(mockk(), registry, caseTags).forCase(case(2)) }.bucket shouldBe "default-bucket"
    }
})
