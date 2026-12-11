package io.smileinspector.cms.entity

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
enum class CaseLinkType {
    REFINEMENT,
}
