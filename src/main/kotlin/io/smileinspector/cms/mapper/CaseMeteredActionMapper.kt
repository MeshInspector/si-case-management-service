package io.smileinspector.cms.mapper

import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.dto.CaseMeteredAction
import io.smileinspector.cms.entity.CaseEventType

data class CaseMeteredActionMapping(
    val operationCode: String,
    val eventType: CaseEventType,
    val metricName: String,
    val permission: String,
    val billable: Boolean = true,
)

object CaseMeteredActionMapper {
    fun map(action: CaseMeteredAction): CaseMeteredActionMapping = when (action) {
        CaseMeteredAction.AI_ARTICULATION -> CaseMeteredActionMapping(
            operationCode = "ai:ARTICULATION_V2",
            eventType = CaseEventType.AI_ARTICULATION_V2_PERFORMED,
            metricName = "ai_articulation_v2",
            permission = Permission.ALLOW_AI_ARTICULATION,
        )

        CaseMeteredAction.AI_SEGMENTATION -> CaseMeteredActionMapping(
            operationCode = "ai:SEGMENTATION_V2",
            eventType = CaseEventType.AI_SEGMENTATION_V2_PERFORMED,
            metricName = "ai_segmentation_v2",
            permission = Permission.ALLOW_AI_SEGMENTATION,
        )

        CaseMeteredAction.AI_SEGMENTATION_GL -> CaseMeteredActionMapping(
            operationCode = "ai:SEGMENTATION_V1",
            eventType = CaseEventType.AI_SEGMENTATION_V1_PERFORMED,
            metricName = "ai_segmentation_v1",
            permission = Permission.ALLOW_AI_SEGMENTATION,
        )

        CaseMeteredAction.AI_ARTICULATION_GL -> CaseMeteredActionMapping(
            operationCode = "ai:ARTICULATION_V1",
            eventType = CaseEventType.AI_ARTICULATION_V1_PERFORMED,
            metricName = "ai_articulation_v1",
            permission = Permission.ALLOW_AI_ARTICULATION,
        )

        CaseMeteredAction.AI_CBCT_SEGMENTATION -> CaseMeteredActionMapping(
            operationCode = "ai:CBCT_SEGMENTATION",
            eventType = CaseEventType.AI_CBCT_SEGMENTATION_PERFORMED,
            metricName = "ai_cbct_segmentation",
            permission = Permission.ALLOW_AI_CBCT_SEGMENTATION,
        )

        CaseMeteredAction.AI_FINAL_POSITION -> CaseMeteredActionMapping(
            operationCode = "ai:FINAL_POSITION",
            eventType = CaseEventType.AI_FINAL_POSITION_PERFORMED,
            metricName = "ai_final_position",
            permission = Permission.ALLOW_AI_FINAL_POSITION,
        )

        CaseMeteredAction.MODEL_PREPARATION -> CaseMeteredActionMapping(
            operationCode = "cloud:MODEL_PREPARATION",
            eventType = CaseEventType.MODEL_PREPARATION_PERFORMED,
            metricName = "model_preparation",
            permission = Permission.ALLOW_MODEL_PREPARATION,
        )
    }
}
