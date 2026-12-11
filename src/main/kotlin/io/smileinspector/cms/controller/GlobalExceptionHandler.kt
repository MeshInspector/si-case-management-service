package io.smileinspector.cms.controller

import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Error
import io.smileinspector.cms.exceptions.BillingOperationException
import io.smileinspector.cms.exceptions.CaseLockedException
import io.smileinspector.cms.exceptions.LimitExceededException
import io.smileinspector.cms.exceptions.ObjectNotFoundException

@Controller
open class GlobalExceptionHandler {

    @Error(exception = IllegalAccessException::class, global = true)
    fun handleIllegalAccess(exception: IllegalAccessException): HttpResponse<Map<String, String>> {
        return HttpResponse.status<Map<String, String>>(HttpStatus.FORBIDDEN).body(mapOf(
            "error" to "Forbidden",
            "message" to (exception.message ?: "You do not have permission to perform this action")
        ))
    }

    @Error(exception = IllegalArgumentException::class, global = true)
    fun handleIllegalArgumentException(exception: IllegalArgumentException): HttpResponse<Map<String, String>> {
        return HttpResponse.badRequest<Map<String, String>>().body(
            mapOf(
                "error" to "Bad Request",
                "message" to (exception.message ?: "Invalid request parameters")
            )
        )
    }

    @Error(exception = ObjectNotFoundException::class, global = true)
    fun handleObjectNotFoundException(exception: ObjectNotFoundException): HttpResponse<Map<String, String>> {
        return HttpResponse.status<Map<String, String>>(HttpStatus.NOT_FOUND).body(
            mapOf(
                "error" to "Not Found",
                "message" to (exception.message ?: "Object Not Found")
            )
        )
    }

    @Error(exception = LimitExceededException::class, global = true)
    fun handleLimitExceededException(exception: LimitExceededException): HttpResponse<Map<String, Any>> {
        return HttpResponse.status<Map<String, Any>>(HttpStatus.CONFLICT).body(
            mapOf(
                "error" to "Conflict",
                "message" to (exception.message ?: "Limit exceeded"),
                "code" to "LIMIT_EXCEEDED",
                "limit" to exception.limit,
                "max" to exception.max,
                "current" to exception.current,
            )
        )
    }

    @Error(exception = CaseLockedException::class, global = true)
    fun handleCaseLockedException(exception: CaseLockedException): HttpResponse<Map<String, String>> {
        return HttpResponse.status<Map<String, String>>(HttpStatus.LOCKED).body(
            mapOf(
                "error" to "Locked",
                "message" to (exception.message ?: "Case ${exception.caseId} is locked by another user")
            )
        )
    }

    @Error(exception = BillingOperationException::class, global = true)
    fun handleBillingOperationException(exception: BillingOperationException): HttpResponse<Map<String, String>> {
        val status = if (exception.upstreamStatus.code in 400..499) {
            HttpStatus.BAD_GATEWAY
        } else {
            HttpStatus.SERVICE_UNAVAILABLE
        }
        return HttpResponse.status<Map<String, String>>(status).body(
            mapOf(
                "error" to "Billing Operation Failed",
                "message" to "Billing operation failed",
            )
        )
    }
}
