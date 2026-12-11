package io.smileinspector.cms.logging

import io.micronaut.context.annotation.Value
import io.micronaut.context.propagation.slf4j.MdcPropagationContext
import io.micronaut.core.propagation.MutablePropagatedContext
import io.micronaut.http.HttpRequest
import io.micronaut.http.annotation.RequestFilter
import io.micronaut.http.annotation.ServerFilter
import io.micronaut.security.utils.SecurityService
import io.smileinspector.cms.service.USER_UID_ATTR
import jakarta.inject.Singleton
import java.util.UUID

@Singleton
@ServerFilter("/**")
class MdcServerFilter(
    private val securityService: SecurityService,
    @Value("\${app.metadata.service-name:unknown-service}") private val serviceName: String,
    @Value("\${app.metadata.service-version:1.0.0}") private val serviceVersion: String,
    @Value("\${app.metadata.environment:local}") private val environment: String,
    @Value("\${app.metadata.host}") private val host: String
) {

    private companion object {
        private const val KEY_TRACE_ID = "trace.id"
        private const val KEY_SPAN_ID = "span.id"
        private const val KEY_SERVICE_NAME = "service.name"
        private const val KEY_SERVICE_VERSION = "service.version"
        private const val KEY_ENVIRONMENT = "environment"
        private const val KEY_PLATFORM = "platform"
        private const val KEY_USER_UID = "user.uid"
        private const val KEY_HOST = "host"

        private const val VALUE_PLATFORM = "server"

        private const val HEADER_TRACE_ID = "x-trace-id"
        private const val HEADER_SPAN_ID = "x-span-id"
    }

    @RequestFilter
    fun putUserMdc(
        request: HttpRequest<*>,
        propagatedContext: MutablePropagatedContext
    ) {
        val auth = securityService.authentication.orElse(null)
        val uid = auth?.attributes?.get(USER_UID_ATTR)?.toString() ?: "Unknown"
        val traceId = request.headers[HEADER_TRACE_ID] ?: UUID.randomUUID().toString() // For now, it's just a placeholder
        val spanId = request.headers[HEADER_SPAN_ID] ?: UUID.randomUUID().toString() // For now, it's just a placeholder

        val mdcMap = mutableMapOf(
            KEY_TRACE_ID to traceId,
            KEY_SPAN_ID to spanId,
            KEY_SERVICE_NAME to serviceName,
            KEY_SERVICE_VERSION to serviceVersion,
            KEY_ENVIRONMENT to environment,
            KEY_PLATFORM to VALUE_PLATFORM,
            KEY_USER_UID to uid,
            KEY_HOST to host
        )
        propagatedContext.add(MdcPropagationContext(mdcMap))
    }
}
