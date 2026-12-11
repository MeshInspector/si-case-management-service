package io.smileinspector.cms.exceptions

class CaseLockedException(
    val caseId: String,
    override val message: String?
) : RuntimeException(message)