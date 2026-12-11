package io.smileinspector.cms.mock

import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Replaces
import io.smileinspector.cms.client.UsersApiClient
import io.smileinspector.cms.client.dto.AccountLimitsDto
import io.smileinspector.cms.client.dto.AccountUidsRequestDto
import io.smileinspector.cms.client.dto.AccountUidsResponseDto
import io.smileinspector.cms.client.dto.AccountWithOwnerDto
import io.smileinspector.cms.client.dto.AppName
import io.smileinspector.cms.client.dto.GroupDto
import io.smileinspector.cms.client.dto.GroupUidsRequestDto
import io.smileinspector.cms.client.dto.GroupUidsResponseDto
import io.smileinspector.cms.client.dto.PermissionsResponseDto
import io.smileinspector.cms.client.dto.RegionRestrictedAccountsDto
import io.smileinspector.cms.client.dto.UserDto
import io.smileinspector.cms.client.dto.UserGroupsDto
import io.smileinspector.cms.client.dto.UserUidsRequestDto
import io.smileinspector.cms.client.dto.UserUidsResponseDto
import jakarta.inject.Singleton
import kotlinx.coroutines.delay
import java.util.UUID

@Factory
class MockUsersApiClientFactory {

    @Replaces(UsersApiClient::class)
    @Singleton
    fun mockUsersApiClient(): UsersApiClient = MockUsersApiClient()
}

class MockUsersApiClient : UsersApiClient {

    companion object {
        val KNOWN_GROUP_UID: UUID = UUID.fromString("00000000-0000-0000-0000-0000000000a1")
        const val KNOWN_GROUP_NAME = "Mock Group"
        val CURRENT_USER_UID: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
        val CURRENT_ACCOUNT_UID: UUID = UUID.fromString("00000000-0000-0000-0000-000000000002")

        private val KNOWN_GROUP = GroupDto(
            name = KNOWN_GROUP_NAME,
            accountUid = CURRENT_ACCOUNT_UID,
            uid = KNOWN_GROUP_UID,
        )

        var assignedGroups: List<GroupDto> = emptyList()
        var availableGroups: List<GroupDto> = listOf(KNOWN_GROUP)
        var accountLimits: AccountLimitsDto = AccountLimitsDto()
        var accountLimitsFailure: Throwable? = null
        var accountLimitsCalls: Int = 0
        var accountLimitsDelayMs: Long = 0
        var regionRestrictedAccountUids: List<UUID> = emptyList()
        var regionRestrictedAccountsFailure: Throwable? = null
        var regionRestrictedAccountsCalls: Int = 0

        fun reset() {
            assignedGroups = emptyList()
            availableGroups = listOf(KNOWN_GROUP)
            accountLimits = AccountLimitsDto()
            accountLimitsFailure = null
            accountLimitsCalls = 0
            accountLimitsDelayMs = 0
            regionRestrictedAccountUids = emptyList()
            regionRestrictedAccountsFailure = null
            regionRestrictedAccountsCalls = 0
        }

        fun assignGroups(vararg groupUids: UUID) {
            assignedGroups = groupUids.map { uid ->
                GroupDto(name = "Group $uid", accountUid = CURRENT_ACCOUNT_UID, uid = uid)
            }
        }
    }

    override suspend fun fetchPermissions(bearer: String): PermissionsResponseDto {
        throw UnsupportedOperationException("Not used in this test")
    }

    override suspend fun getUsersByUids(requestDto: UserUidsRequestDto): UserUidsResponseDto {
        val users = requestDto.uids.map { uid ->
            UserDto(
                firstName = "Test",
                lastName = "User",
                email = "test.user@example.com",
                accountUid = UUID.randomUUID(),
                accountName = "Test Account",
                username = "testuser",
                disabled = false,
                systemUser = false,
                uid = uid
            )
        }
        return UserUidsResponseDto(users)
    }

    override suspend fun getUserByUid(uid: UUID): UserDto {
        return UserDto(
            firstName = "Test",
            lastName = "User",
            email = "test.user@example.com",
            accountUid = UUID.randomUUID(),
            accountName = "Test Account",
            username = "testuser",
            disabled = false,
            systemUser = false,
            uid = UUID.randomUUID()
        )
    }

    override suspend fun getCurrentUser(): UserDto {
        return UserDto(
            firstName = "Test",
            lastName = "User",
            email = "test.user@example.com",
            accountUid = UUID.randomUUID(),
            accountName = "Test Account",
            username = "testuser",
            disabled = false,
            systemUser = false,
            uid = CURRENT_USER_UID,
        )
    }

    override suspend fun getCurrentUserGroups(): UserGroupsDto {
        return UserGroupsDto(
            userUid = CURRENT_USER_UID,
            assignedGroups = assignedGroups,
            availableGroups = availableGroups,
        )
    }

    override suspend fun getGroupsByUids(requestDto: GroupUidsRequestDto): GroupUidsResponseDto {
        val known = (assignedGroups + availableGroups).associateBy { it.uid }
        return GroupUidsResponseDto(requestDto.uids.mapNotNull { known[it] })
    }

    override suspend fun fetchAccountLimits(accountUid: UUID): AccountLimitsDto {
        accountLimitsCalls++
        if (accountLimitsDelayMs > 0) delay(accountLimitsDelayMs)
        accountLimitsFailure?.let { throw it }
        return accountLimits
    }

    override suspend fun getAccountsByUids(requestDto: AccountUidsRequestDto): AccountUidsResponseDto {
        val accounts = requestDto.uids.map { uid ->
            AccountWithOwnerDto(
                uid = uid.toString(),
                accountName = "Test Account",
                disabled = false,
                ownerUid = null,
                appName = AppName.SMILEINSPECTOR,
                ownerFirstName = "",
                ownerLastName = "",
                ownerEmail = "owner@example.com",
                systemAccount = false,
            )
        }
        return AccountUidsResponseDto(accounts)
    }

    override suspend fun getRegionRestrictedAccounts(): RegionRestrictedAccountsDto {
        regionRestrictedAccountsCalls++
        regionRestrictedAccountsFailure?.let { throw it }
        return RegionRestrictedAccountsDto(regionRestrictedAccountUids)
    }
}
