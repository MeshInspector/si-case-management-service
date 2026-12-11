package io.smileinspector.cms.helper

import io.smileinspector.cms.client.dto.UserDto
import io.smileinspector.cms.dto.CaseTagResponseDto
import io.smileinspector.cms.dto.CommentTagResponseDto
import io.smileinspector.cms.dto.WorkflowJobType
import io.smileinspector.cms.entity.CaseEventType
import io.smileinspector.cms.projection.CaseHistoryItem

object FormatUtils {
    val eventLogFormatterBuilder = mapOf<CaseEventType, (logHistoryItem: CaseHistoryItem, user: UserDto?) -> String>(
        CaseEventType.CASE_CREATED to { item, user ->
            val caseName = item.payload["caseName"]
            val caseCode = item.payload["caseCode"]
            "Case with name $caseName and code $caseCode was created by ${formatUserName(user)}."
        },
        CaseEventType.CASE_UPDATED to { _, user ->
            "Case was updated by ${formatUserName(user)}."
        },
        CaseEventType.CASE_LOCKED to { _, user ->
            "Case was locked by ${formatUserName(user)}."
        },
        CaseEventType.CASE_UNLOCKED to { _, user ->
            "Case was unlocked by ${formatUserName(user)}."
        },
        CaseEventType.STATUS_CHANGED to { item, user ->
            val fromStatus = item.payload["fromStatus"]
            val toStatus = item.payload["toStatus"]
            "Status changed from $fromStatus to $toStatus by ${formatUserName(user)}."
        },
        CaseEventType.APPROVAL_STATUS_CHANGED to { item, user ->
            val fromApprovalStatus = item.payload["fromApprovalStatus"]
            val toApprovalStatus = item.payload["toApprovalStatus"]
            "Approval status changed from $fromApprovalStatus to $toApprovalStatus by ${formatUserName(user)}."
        },
        CaseEventType.COMMENT_ADDED to { item, user ->
            val content = item.payload["commentContent"]
            "Comment added by ${formatUserName(user)}: \"$content\""
        },
        CaseEventType.COMMENT_REMOVED to { item, user ->
            val content = item.payload["commentContent"]
            "Comment removed by ${formatUserName(user)}: \"$content\""
        },
        CaseEventType.COMMENT_TAGS_MODIFIED to { item, user ->
            val tagContent = formatTagContent(item.payload["commentTags"])
            "Comment tags modified by ${formatUserName(user)}: \"$tagContent\""
        },
        CaseEventType.COMMENT_TAGS_REMOVED to { item, user ->
            val tagContent = formatTagContent(item.payload["commentTags"])
            "Comment tags removed by ${formatUserName(user)}: \"$tagContent\""
        },
        CaseEventType.CASE_TAGS_MODIFIED to { item, user ->
            val tagContent = formatTagContent(item.payload["caseTags"])
            "Case tags modified by ${formatUserName(user)}: \"$tagContent\""
        },
        CaseEventType.CASE_TAGS_REMOVED to { item, user ->
            val tagContent = formatTagContent(item.payload["caseTags"])
            "Case tags removed by ${formatUserName(user)}: \"$tagContent\""
        },
        CaseEventType.FILE_UPLOADED to { item, user ->
            val fileName = item.payload["fileName"]
            "File $fileName was uploaded by ${formatUserName(user)}."
        },
        CaseEventType.FILE_DELETED to { item, user ->
            val fileName = item.payload["fileName"]
            "File $fileName was deleted by ${formatUserName(user)}."
        },
        CaseEventType.SYNC_STARTED to { _, user ->
            "Case locked by ${formatUserName(user)} (synchronization started)."
        },
        CaseEventType.SYNC_COMPLETED to { _, user ->
            "Case unlocked by ${formatUserName(user)} (synchronization completed)."
        },
        CaseEventType.REVISION_REJECTED to { item, user ->
            val revisionName = item.payload["revisionName"]
            val revisionUid = item.payload["revisionUid"]
            val comment = (item.payload["comment"] as? String)?.takeIf { it.isNotBlank() }
            val rejected = "Setup $revisionName ($revisionUid) was rejected by ${formatUserName(user)}."
            if (comment == null) rejected else "$rejected Comment: \"$comment\""
        },
        CaseEventType.REVISION_APPROVED to { item, user ->
            val revisionName = item.payload["revisionName"]
            val revisionUid = item.payload["revisionUid"]
            "Setup $revisionName ($revisionUid) was approved by ${formatUserName(user)}."
        },
        CaseEventType.PATIENT_LINK_SHARED to { item, user ->
            val ref = (item.payload["ref"] as? String)?.takeIf { it.isNotBlank() }
            val revisionName = (item.payload["revisionName"] as? String)?.takeIf { it.isNotBlank() }
            val link = if (ref == null) "Patient viewer link" else "Patient viewer link $ref"
            if (revisionName == null) "$link was shared by ${formatUserName(user)}."
            else "$link for setup $revisionName was shared by ${formatUserName(user)}."
        },
        CaseEventType.CASE_EXPORTED to { item, user ->
            val caseType = formatCaseType(item.payload["caseType"])
            "Case was exported with type $caseType by ${formatUserName(user)}."
        },
        CaseEventType.AI_ARTICULATION_V1_PERFORMED to { _, user ->
            "AI articulation v1 was performed by ${formatUserName(user)}."
        },
        CaseEventType.AI_ARTICULATION_V2_PERFORMED to { _, user ->
            "AI articulation v2 was performed by ${formatUserName(user)}."
        },
        CaseEventType.AI_SEGMENTATION_V1_PERFORMED to { _, user ->
            "AI segmentation v1 was performed by ${formatUserName(user)}."
        },
        CaseEventType.AI_SEGMENTATION_V2_PERFORMED to { _, user ->
            "AI segmentation v2 was performed by ${formatUserName(user)}."
        },
        CaseEventType.AI_CBCT_SEGMENTATION_PERFORMED to { _, user ->
            "AI CBCT segmentation was performed by ${formatUserName(user)}."
        },
        CaseEventType.AI_FINAL_POSITION_PERFORMED to { _, user ->
            "AI final position was performed by ${formatUserName(user)}."
        },
        CaseEventType.MODEL_PREPARATION_PERFORMED to { _, user ->
            "Model preparation was performed by ${formatUserName(user)}."
        },
        CaseEventType.AI_JOB_STARTED to { item, user ->
            "${formatJobType(item.payload["jobType"])} job was started by ${formatUserName(user)}."
        },
        CaseEventType.AI_JOB_FAILED to { item, user ->
            "${formatJobType(item.payload["jobType"])} job of ${formatUserName(user)} failed: ${item.payload["error"]}"
        },
    )

    private fun formatJobType(jobType: Any?): String =
        WorkflowJobType.entries.find { it.name == jobType }?.label ?: "AI"

    private val caseTypeDisplayNames = mapOf(
        "RETAINER" to "Retainer",
        "NIGHTGUARDS" to "Nightguards",
        "ORTHODONTIC" to "Orthodontic",
        "ORTHODONTICAL" to "Orthodontic",
        "BRACES" to "Braces",
        "ALIGNER" to "Aligner",
        "MODEL_PREPARATION" to "Model Preparation",
    )

    fun formatCaseType(caseType: Any?): String {
        val key = caseType?.toString() ?: return "Unknown"
        return caseTypeDisplayNames[key.uppercase()] ?: key
    }

    fun formatUserName(user: UserDto?): String =
        if (user == null) "Non-Member User" else
            if (user.firstName.isEmpty() && user.lastName.isEmpty()) user.email
            else "${user.firstName} ${user.lastName}"

    fun formatTagContent(tags: Any?): String {
        val nameValues = (tags as? List<Any?>).orEmpty().mapNotNull {
            when (it) {
                is CommentTagResponseDto -> it.name to it.value
                is CaseTagResponseDto -> it.name to it.value
                else -> null
            }
        }
        return nameValues.joinToString(", ") { (name, value) ->
            if (value.isNullOrBlank()) name else "$name:$value"
        }
    }
}
