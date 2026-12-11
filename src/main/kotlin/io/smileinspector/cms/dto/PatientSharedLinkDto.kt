package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.projection.CaseHistoryItem
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

@Serdeable
@Introspected
data class PatientSharedLinkDto(
    val ref: String,
    val revisionName: String?,
    val revisionUid: String?,
    val filePaths: List<String>,
    val sharedBy: String,
    val createdAt: OffsetDateTime,
    val expiresAt: OffsetDateTime?,
    val viewerLinkUrl: String,
) {
    companion object {
        fun from(item: CaseHistoryItem, viewerLinkUrl: (String) -> String): PatientSharedLinkDto? {
            val ref = (item.payload["ref"] as? String)?.takeIf { it.isNotBlank() } ?: return null
            return PatientSharedLinkDto(
                ref = ref,
                revisionName = (item.payload["revisionName"] as? String)?.takeIf { it.isNotBlank() },
                revisionUid = (item.payload["revisionUid"] as? String)?.takeIf { it.isNotBlank() },
                filePaths = (item.payload["filePaths"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                sharedBy = item.payload["username"] as? String ?: "",
                createdAt = item.createdAt,
                expiresAt = (item.payload["expireAt"] as? Number)
                    ?.let { OffsetDateTime.ofInstant(Instant.ofEpochMilli(it.toLong()), ZoneOffset.UTC) },
                viewerLinkUrl = viewerLinkUrl(ref),
            )
        }
    }
}

@Serdeable
@Introspected
data class PatientSharedLinkListResponse(val items: List<PatientSharedLinkDto> = emptyList())
