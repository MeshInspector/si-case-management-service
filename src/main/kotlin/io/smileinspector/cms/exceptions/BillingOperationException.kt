package io.smileinspector.cms.exceptions

import io.micronaut.http.HttpStatus

class BillingOperationException(
    val upstreamStatus: HttpStatus,
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
