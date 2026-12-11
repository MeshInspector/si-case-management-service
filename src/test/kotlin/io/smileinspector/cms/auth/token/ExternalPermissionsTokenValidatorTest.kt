package io.smileinspector.cms.auth.token

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.maps.shouldNotContainKey
import io.kotest.matchers.shouldBe
import io.micronaut.http.HttpRequest
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.smileinspector.cms.client.UsersApiClient
import io.smileinspector.cms.client.dto.PermissionsResponseDto
import io.smileinspector.cms.controller.HEALTH_CHECK_PATH
import io.smileinspector.cms.service.ACCOUNT_UID_ATTR
import io.smileinspector.cms.service.REGION_RESTRICTED_ACCESS_ATTR
import io.smileinspector.cms.service.RESTRICTED_CASE_CODE_ATTR
import io.smileinspector.cms.service.RESTRICTED_FILE_PATHS_ATTR
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.reactive.asFlow
import kotlinx.coroutines.reactive.awaitFirst
import java.util.UUID

class ExternalPermissionsTokenValidatorTest : StringSpec({
    val accountUid = UUID.randomUUID()

    fun permissions(
        restrictions: PermissionsResponseDto.AdditionalRestrictions?,
        regionRestrictedAccess: Boolean = false,
    ) = PermissionsResponseDto(
        userUid = UUID.randomUUID(),
        userEmail = "anonymous",
        disabled = false,
        username = "Anonymous User",
        accountUid = accountUid,
        accountName = "Account",
        permissions = listOf(PermissionsResponseDto.Permission(UUID.randomUUID(), "cms_cases_read")),
        additionalRestrictions = restrictions,
        regionRestrictedAccess = regionRestrictedAccess,
    )

    "puts case and file restrictions into the authentication attributes" {
        val usersApiClient = mockk<UsersApiClient>()
        coEvery { usersApiClient.fetchPermissions("Bearer pt-1") } returns permissions(
            PermissionsResponseDto.AdditionalRestrictions(caseCode = "CASE-1", filePaths = listOf("a.stl"))
        )

        val auth = ExternalPermissionsTokenValidator(usersApiClient).validateToken("pt-1", mockk(relaxed = true)).awaitFirst()

        auth.attributes[ACCOUNT_UID_ATTR] shouldBe accountUid
        auth.attributes[RESTRICTED_CASE_CODE_ATTR] shouldBe "CASE-1"
        auth.attributes[RESTRICTED_FILE_PATHS_ATTR] shouldBe listOf("a.stl")
    }

    "leaves restriction attributes out when the token has none" {
        val usersApiClient = mockk<UsersApiClient>()
        coEvery { usersApiClient.fetchPermissions("Bearer jwt") } returns permissions(null)

        val auth = ExternalPermissionsTokenValidator(usersApiClient).validateToken("jwt", mockk(relaxed = true)).awaitFirst()

        auth.attributes shouldNotContainKey RESTRICTED_CASE_CODE_ATTR
        auth.attributes shouldNotContainKey RESTRICTED_FILE_PATHS_ATTR
    }

    "puts the region restricted access flag into the authentication attributes" {
        val usersApiClient = mockk<UsersApiClient>()
        coEvery { usersApiClient.fetchPermissions("Bearer restricted") } returns permissions(null, regionRestrictedAccess = true)
        coEvery { usersApiClient.fetchPermissions("Bearer plain") } returns permissions(null)

        val validator = ExternalPermissionsTokenValidator(usersApiClient)

        validator.validateToken("restricted", mockk(relaxed = true)).awaitFirst()
            .attributes[REGION_RESTRICTED_ACCESS_ATTR] shouldBe true
        validator.validateToken("plain", mockk(relaxed = true)).awaitFirst()
            .attributes[REGION_RESTRICTED_ACCESS_ATTR] shouldBe false
    }

    "does not resolve permissions for the health check" {
        val usersApiClient = mockk<UsersApiClient>()

        val authentications = ExternalPermissionsTokenValidator(usersApiClient)
            .validateToken("pt-probe", HttpRequest.GET<Any>(HEALTH_CHECK_PATH)).asFlow().toList()

        authentications.shouldBeEmpty()
        coVerify(exactly = 0) { usersApiClient.fetchPermissions(any()) }
    }
})
