package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
enum class CaseLinkRelation {
    REFINED_CASE,
    REFINEMENT,
}
