package io.smileinspector.cms.region

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.micronaut.serde.ObjectMapper
import io.mockk.mockk
import io.smileinspector.cms.client.UsersApiClient
import io.smileinspector.cms.client.dto.RegionRestrictedAccountsDto
import java.util.UUID

class RegionRestrictedAccountsProviderTest : StringSpec({
    "caches the restricted account uids between calls" {
        val usAccount = UUID.randomUUID()
        val usersApiClient = mockk<UsersApiClient>()
        coEvery { usersApiClient.getRegionRestrictedAccounts() } returns RegionRestrictedAccountsDto(listOf(usAccount))

        val provider = RegionRestrictedAccountsProvider(usersApiClient, 60)

        provider.get() shouldBe setOf(usAccount)
        provider.get() shouldBe setOf(usAccount)
        coVerify(exactly = 1) { usersApiClient.getRegionRestrictedAccounts() }
    }

    "does not cache a failed lookup" {
        val usAccount = UUID.randomUUID()
        val usersApiClient = mockk<UsersApiClient>()
        coEvery { usersApiClient.getRegionRestrictedAccounts() } throws IllegalStateException("UMS down") andThen
            RegionRestrictedAccountsDto(listOf(usAccount))

        val provider = RegionRestrictedAccountsProvider(usersApiClient, 60)

        shouldThrow<IllegalStateException> { provider.get() }
        provider.get() shouldBe setOf(usAccount)
    }

    "rejects a response without the account uids instead of treating it as no restricted accounts" {
        val usersApiClient = mockk<UsersApiClient>()
        coEvery { usersApiClient.getRegionRestrictedAccounts() } returns
            ObjectMapper.getDefault().readValue("{}", RegionRestrictedAccountsDto::class.java)

        val provider = RegionRestrictedAccountsProvider(usersApiClient, 60)

        shouldThrow<IllegalStateException> { provider.get() }
    }
})
