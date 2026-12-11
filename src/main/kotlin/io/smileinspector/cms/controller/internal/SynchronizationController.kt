package io.smileinspector.cms.controller.internal

import io.micronaut.http.HttpResponse
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Consumes
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Produces
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.micronaut.security.annotation.Secured
import io.micronaut.security.rules.SecurityRule
import io.smileinspector.cms.dto.SyncStateResponse
import io.swagger.v3.oas.annotations.tags.Tag

@Controller("/v1/sync")
@Tag(name = "Synchronization")
@OpenAPIGroup("private")
open class SynchronizationController {

    @Get("/state")
    @Secured(SecurityRule.IS_ANONYMOUS)
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.ALL)
    open suspend fun syncState(): HttpResponse<SyncStateResponse> = HttpResponse.ok(SyncStateResponse())
}
