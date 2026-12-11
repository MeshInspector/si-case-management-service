package io.smileinspector.cms.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.storage.region.AccountRegion
import io.smileinspector.cms.storage.region.AccountRegionRepository
import io.smileinspector.cms.storage.region.RegionalStorageResolver
import java.util.UUID

class CaseRegionServiceTest : StringSpec({

    val accountUid = UUID.randomUUID()

    "a refinement inherits the parent region and ignores the requested one" {
        val repo = mockk<AccountRegionRepository>()
        val resolver = mockk<RegionalStorageResolver>()
        val parent = Case(id = 7, code = "PARENT", patientFirstName = "p", patientLastName = "p", accountUid = accountUid)
        coEvery { resolver.regionOf(parent) } returns "eu-central-1"

        CaseRegionService(repo, resolver, "us-east-1").regionForNewCase(accountUid, "us-east-1", parent) shouldBe "eu-central-1"
        coVerify(exactly = 0) { repo.findAccountRegion(any()) }
    }

    "an account without a region row gets the configured default region" {
        val repo = mockk<AccountRegionRepository>()
        coEvery { repo.findAccountRegion(accountUid) } returns null

        CaseRegionService(repo, mockk(), "us-east-1").regionForNewCase(accountUid, null) shouldBe "us-east-1"
    }

    "a requested region must be one of the enabled regions when the account limits them" {
        val repo = mockk<AccountRegionRepository>()
        coEvery { repo.findAccountRegion(accountUid) } returns
            AccountRegion(accountUid, "eu-central-1", enabledRegions = setOf("eu-central-1", "ru"))
        coEvery { repo.findPublicRegions() } returns setOf("us-east-1", "eu-central-1")

        val service = CaseRegionService(repo, mockk(), "us-east-1")
        service.regionForNewCase(accountUid, "eu-central-1") shouldBe "eu-central-1"
        shouldThrow<IllegalArgumentException> { service.regionForNewCase(accountUid, "us-east-1") }
        shouldThrow<IllegalArgumentException> { service.regionForNewCase(accountUid, "ru") }
    }

    "an account without enabled regions can only use its default region" {
        val repo = mockk<AccountRegionRepository>()
        coEvery { repo.findPublicRegions() } returns setOf("us-east-1", "eu-central-1")
        coEvery { repo.findAccountRegion(accountUid) } returns null

        val service = CaseRegionService(repo, mockk(), "us-east-1")
        service.regionForNewCase(accountUid, "us-east-1") shouldBe "us-east-1"
        shouldThrow<IllegalArgumentException> { service.regionForNewCase(accountUid, "eu-central-1") }

        coEvery { repo.findAccountRegion(accountUid) } returns AccountRegion(accountUid, "eu-central-1")
        service.regionForNewCase(accountUid, "eu-central-1") shouldBe "eu-central-1"
        shouldThrow<IllegalArgumentException> { service.regionForNewCase(accountUid, "us-east-1") }
    }
})
