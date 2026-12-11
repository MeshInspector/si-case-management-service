package io.smileinspector.cms.auth.token

import io.micronaut.core.annotation.NonNull
import io.micronaut.core.annotation.Nullable
import io.micronaut.core.order.Ordered
import io.micronaut.http.HttpRequest
import io.micronaut.security.authentication.Authentication
import io.micronaut.security.token.validator.TokenValidator
import io.smileinspector.cms.client.UsersApiClient
import io.smileinspector.cms.client.dto.PermissionsResponseDto
import io.smileinspector.cms.controller.HEALTH_CHECK_PATH
import io.smileinspector.cms.service.ACCOUNT_NAME_ATTR
import io.smileinspector.cms.service.ACCOUNT_UID_ATTR
import io.smileinspector.cms.service.REGION_RESTRICTED_ACCESS_ATTR
import io.smileinspector.cms.service.RESTRICTED_CASE_CODE_ATTR
import io.smileinspector.cms.service.RESTRICTED_FILE_PATHS_ATTR
import io.smileinspector.cms.service.USER_DISABLED_ATTR
import io.smileinspector.cms.service.USER_EMAIL_ATTR
import io.smileinspector.cms.service.USER_TOKEN_ATTR
import io.smileinspector.cms.service.USER_UID_ATTR
import jakarta.inject.Singleton
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.reactive.asPublisher
import org.reactivestreams.Publisher
import org.slf4j.LoggerFactory

@Singleton
class ExternalPermissionsTokenValidator(
    private val usersApiClient: UsersApiClient
) : TokenValidator<HttpRequest<*>>, Ordered {

    private val log = LoggerFactory.getLogger(this::class.java)

    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE

    override fun validateToken(
        token: @NonNull String,
        request: @Nullable HttpRequest<*>
    ): @NonNull Publisher<Authentication> = flow {
        if (request?.path == HEALTH_CHECK_PATH) return@flow // Do not load UMS on status page
        runCatching { usersApiClient.fetchPermissions("Bearer $token") }
            .onSuccess { emit(buildAuth(it, token)) }
            .onFailure { log.debug("ExternalPermissionsTokenValidator => External auth failed", it) }
    }.asPublisher()

    private fun buildAuth(response: PermissionsResponseDto, token: String): Authentication =
        Authentication.build(
            response.username,
            response.permissions.map { it.permissionCode },
            buildMap {
                put(USER_UID_ATTR, response.userUid)
                put(USER_EMAIL_ATTR, response.userEmail)
                put(USER_DISABLED_ATTR, response.disabled)
                put(ACCOUNT_UID_ATTR, response.accountUid)
                put(ACCOUNT_NAME_ATTR, response.accountName)
                put(USER_TOKEN_ATTR, token)
                put(REGION_RESTRICTED_ACCESS_ATTR, response.regionRestrictedAccess)
                response.additionalRestrictions?.caseCode?.let { put(RESTRICTED_CASE_CODE_ATTR, it) }
                response.additionalRestrictions?.filePaths?.let { put(RESTRICTED_FILE_PATHS_ATTR, it) }
            }
        )
}
