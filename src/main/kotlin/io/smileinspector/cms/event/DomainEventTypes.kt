package io.smileinspector.cms.event

object DomainEventTypes {
    const val CASE_CREATED = "case.created"
    const val CASE_FILES_CHANGED = "case.files.changed"
    const val CASE_STATUS_CHANGED = "case.status.changed"
    const val CASE_LOCKED = "case.locked"
    const val CASE_UNLOCKED = "case.unlocked"
    const val REVISION_APPROVED = "revision.approved"
    const val REVISION_REJECTED = "revision.rejected"
}
