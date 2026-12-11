package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
enum class CaseMeteredAction {
    AI_ARTICULATION,
    AI_SEGMENTATION,
    AI_SEGMENTATION_GL,
    AI_ARTICULATION_GL,
    AI_CBCT_SEGMENTATION,
    AI_FINAL_POSITION,
    MODEL_PREPARATION,
}
