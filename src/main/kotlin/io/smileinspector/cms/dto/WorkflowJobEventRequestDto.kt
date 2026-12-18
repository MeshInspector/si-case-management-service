package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.Size
import java.util.UUID

enum class WorkflowJobEvent { STARTED, FAILED }

enum class WorkflowJobType(val label: String) {
    SEGMENTATION("AI segmentation"),
    ARTICULATION("AI articulation"),
    CBCT_SEGMENTATION("AI CBCT segmentation"),
    MODEL_PREPARATION("Model preparation"),
    FINAL_POSITION("AI final position"),
}

@Serdeable
@Introspected
data class WorkflowJobEventRequestDto(
    val event: WorkflowJobEvent,
    val jobType: WorkflowJobType,
    val jobId: UUID,

    @field:Size(max = 1000)
    val error: String? = null,
)
