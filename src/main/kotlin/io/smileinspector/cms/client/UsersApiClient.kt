package io.smileinspector.cms.client

import io.micronaut.http.HttpHeaders
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Header
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Post
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.ReadTimeoutException
import io.micronaut.http.client.exceptions.ResponseClosedException
import io.micronaut.retry.annotation.Retryable
import io.smileinspector.cms.client.dto.AccountLimitsDto
import io.smileinspector.cms.client.dto.AccountUidsRequestDto
import io.smileinspector.cms.client.dto.AccountUidsResponseDto
import io.smileinspector.cms.client.dto.GroupUidsRequestDto
import io.smileinspector.cms.client.dto.GroupUidsResponseDto
import io.smileinspector.cms.client.dto.PermissionsResponseDto
import io.smileinspector.cms.client.dto.RegionRestrictedAccountsDto
import io.smileinspector.cms.client.dto.UserDto
import io.smileinspector.cms.client.dto.UserGroupsDto
import io.smileinspector.cms.client.dto.UserUidsRequestDto
import io.smileinspector.cms.client.dto.UserUidsResponseDto
import java.util.UUID

@Client(id = "users-api")
@Retryable(
    attempts = "3",
    delay = "100ms",
    includes = [ResponseClosedException::class, ReadTimeoutException::class],
)
interface UsersApiClient {
    @Get(value = "/v1/users/current/permissions")
    suspend fun fetchPermissions(@Header(HttpHeaders.AUTHORIZATION) bearer: String): PermissionsResponseDto

    @Post(value = "/v1/users/by-uids")
    suspend fun getUsersByUids(@Body requestDto: UserUidsRequestDto): UserUidsResponseDto

    @Get(value = "/v1/users/{uid}")
    suspend fun getUserByUid(@PathVariable uid: UUID): UserDto

    @Get(value = "/v1/users/current")
    suspend fun getCurrentUser(): UserDto

    @Get(value = "/v1/users/current/groups")
    suspend fun getCurrentUserGroups(): UserGroupsDto

    @Post(value = "/v1/groups/by-uids")
    suspend fun getGroupsByUids(@Body requestDto: GroupUidsRequestDto): GroupUidsResponseDto

    @Get(value = "/v1/accounts/{accountUid}/limits")
    suspend fun fetchAccountLimits(@PathVariable accountUid: UUID): AccountLimitsDto

    @Post(value = "/v1/accounts/by-uids")
    suspend fun getAccountsByUids(@Body requestDto: AccountUidsRequestDto): AccountUidsResponseDto

    @Get(value = "/v1/accounts/region-restricted")
    suspend fun getRegionRestrictedAccounts(): RegionRestrictedAccountsDto
}
