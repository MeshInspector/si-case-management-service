package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.projection.FolderFileProjection
import io.smileinspector.cms.projection.SubfolderStatusProjection
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
enum class FolderItemType { FOLDER, FILE }

// One flat polymorphic item; the client branches on `type`.
@Serdeable
@Introspected
data class FolderItemDto(
    val type: FolderItemType,
    val name: String,            // FOLDER: segment name; FILE: last path segment
    val path: String,            // FOLDER: full prefix "contracts/legal/"; FILE: its key
    val status: String,          // FOLDER: UPLOADED|SYNCHRONIZING; FILE: PENDING|UPLOADED|REUPLOAD
    val uid: UUID? = null,       // FILE only
    val fileSize: Long? = null,  // FILE only
    val createdAt: OffsetDateTime? = null, // FILE only
    val updatedAt: OffsetDateTime? = null, // FILE only
) {
    companion object {
        fun folder(parentPath: String, sub: SubfolderStatusProjection) = FolderItemDto(
            type = FolderItemType.FOLDER,
            name = sub.subfolder,
            path = "$parentPath${sub.subfolder}/",
            status = sub.status,
        )

        fun file(file: FolderFileProjection) = FolderItemDto(
            type = FolderItemType.FILE,
            name = file.key.substringAfterLast('/'),
            path = file.key,
            status = file.status,
            uid = file.uid,
            fileSize = file.fileSize,
            createdAt = file.createdAt,
            updatedAt = file.updatedAt,
        )
    }
}
