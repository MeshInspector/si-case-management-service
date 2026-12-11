package io.smileinspector.cms.config

import io.micronaut.openapi.annotation.OpenAPIGroupInfo
import io.swagger.v3.oas.annotations.OpenAPIDefinition
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType
import io.swagger.v3.oas.annotations.info.Info
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.security.SecurityScheme
import io.swagger.v3.oas.annotations.tags.Tag

@OpenAPIDefinition(
    info = Info(
        title = "Case Management API",
        version = "1.0.0",
        description = "The Case Management API provides a complete set of endpoints for creating, updating, retrieving, and managing cases in SmileInspector. It supports the full operational workflow around a case, including status changes, approval updates, revision handling, comments, comment tags, file uploads and downloads, lock state management, and event history."
    ),
    security = [SecurityRequirement(name = "bearerAuth")],
)
@SecurityScheme(
    name = "bearerAuth",
    type = SecuritySchemeType.HTTP,
    scheme = "bearer"
)
@OpenAPIGroupInfo(
    names = ["public"],
    info = OpenAPIDefinition(
        info = Info(
            title = "Case Management API",
            version = "1.0.0",
            description = "The Case Management API provides a complete set of endpoints for creating, updating, retrieving, and managing cases in SmileInspector. It supports the full operational workflow around a case, including status changes, approval updates, revision handling, comments, comment tags, file uploads and downloads, lock state management, and event history."
        ),
        security = [SecurityRequirement(name = "bearerAuth")],
        tags = [
            Tag(name = "Cases", description = "CRUD operations for cases"),
            Tag(name = "Case Actions", description = "Case export and billable case actions"),
            Tag(name = "Case Status", description = "Case status and approval management"),
            Tag(name = "Case Revisions", description = "Case revision management"),
            Tag(name = "Case History", description = "Case event history"),
            Tag(name = "Files", description = "Case file upload, download and management"),
            Tag(name = "Comments", description = "Case comments management"),
            Tag(name = "Comment Tags", description = "Tags for case comments"),
        ]
    )
)
@OpenAPIGroupInfo(
    names = ["private"],
    info = OpenAPIDefinition(
        info = Info(
            title = "Case Management API (Private)",
            version = "1.0.0",
            description = "The Case Management API provides a complete set of endpoints for creating, updating, retrieving, and managing cases in SmileInspector. It supports the full operational workflow around a case, including status changes, approval updates, revision handling, comments, comment tags, file uploads and downloads, lock state management, and event history."
        ),
        security = [SecurityRequirement(name = "bearerAuth")],
        tags = [
            Tag(name = "Cases", description = "CRUD operations for cases, copy and sync management"),
            Tag(name = "Case Actions", description = "Case export and billable case actions"),
            Tag(name = "Case Status", description = "Case status and approval management"),
            Tag(name = "Case Revisions", description = "Case revision management"),
            Tag(name = "Case History", description = "Case event history"),
            Tag(name = "Files", description = "Case file upload, download, diff and lock-free operations"),
            Tag(name = "Comments", description = "Case comments management"),
            Tag(name = "Comment Tags", description = "Tags for case comments"),
            Tag(name = "Synchronization", description = "Synchronization state"),
        ]
    )
)
object OpenApiDefinition
