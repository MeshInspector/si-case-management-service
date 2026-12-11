package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.projection.SyncingCaseProjection

@Serdeable
@Introspected
data class SyncingCasesResponse(val items: List<SyncingCaseProjection> = emptyList())
