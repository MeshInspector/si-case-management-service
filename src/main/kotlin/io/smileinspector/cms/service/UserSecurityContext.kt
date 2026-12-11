package io.smileinspector.cms.service

import io.micronaut.security.utils.SecurityService
import io.smileinspector.cms.auth.permission.Permission
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.util.UUID

const val USER_UID_ATTR = "userUid"
const val USER_EMAIL_ATTR = "userEmail"
const val USER_DISABLED_ATTR = "disabled"
const val ACCOUNT_UID_ATTR = "accountUid"
const val ACCOUNT_NAME_ATTR = "accountName"
const val USER_TOKEN_ATTR = "token"
const val RESTRICTED_CASE_CODE_ATTR = "restrictedCaseCode"
const val RESTRICTED_FILE_PATHS_ATTR = "restrictedFilePaths"
const val REGION_RESTRICTED_ACCESS_ATTR = "regionRestrictedAccess"

@Singleton
open class UserSecurityContext(private val securityService: SecurityService) {
    private val log = LoggerFactory.getLogger(this::class.java)

    open fun getCurrentUserUid(): UUID {
        val authentication = securityService.authentication.orElseThrow {
            IllegalStateException("User is not authenticated")
        }
        return authentication.attributes[USER_UID_ATTR] as UUID
    }

    open fun getAccountUid(): UUID {
        val authentication = securityService.authentication.orElseThrow {
            IllegalStateException("User is not authenticated")
        }
        return authentication.attributes[ACCOUNT_UID_ATTR] as UUID
    }

    open fun getAccountName(): String {
        val authentication = securityService.authentication.orElseThrow {
            IllegalStateException("User is not authenticated")
        }
        return authentication.attributes[ACCOUNT_NAME_ATTR] as String
    }

    open fun getBearerToken(): String? {
        val token = securityService.authentication.orElse(null)
            ?.attributes?.get(USER_TOKEN_ATTR) as? String
            ?: return null
        return "Bearer $token"
    }

    open fun getRestrictedCaseCode(): String? =
        securityService.authentication.orElse(null)?.attributes?.get(RESTRICTED_CASE_CODE_ATTR) as? String

    open fun getRestrictedFilePaths(): Set<String>? =
        (securityService.authentication.orElse(null)?.attributes?.get(RESTRICTED_FILE_PATHS_ATTR) as? Collection<*>)
            ?.mapTo(mutableSetOf()) { it.toString() }

    open fun hasPermission(permission: String): Boolean {
        val authentication = securityService.authentication.orElseThrow {
            IllegalStateException("User is not authenticated")
        }
        return authentication.roles.contains(permission)
    }

    open fun hasRootPermission(): Boolean {
        val authentication = securityService.authentication.orElseThrow {
            IllegalStateException("User is not authenticated")
        }
        return authentication.roles.contains(Permission.ROOT_ADMIN)
    }

    open fun isRegionRestricted(): Boolean {
        val authentication = securityService.authentication.orElseThrow {
            IllegalStateException("User is not authenticated")
        }
        return authentication.attributes[REGION_RESTRICTED_ACCESS_ATTR] == true &&
            authentication.roles.contains(Permission.ROOT_ADMIN)
    }

    open fun hasAccountAdminPermission(): Boolean {
        val authentication = securityService.authentication.orElseThrow {
            IllegalStateException("User is not authenticated")
        }
        return authentication.roles.contains(Permission.ACCOUNT_ADMIN)
    }
}
