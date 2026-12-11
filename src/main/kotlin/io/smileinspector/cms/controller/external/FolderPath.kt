package io.smileinspector.cms.controller.external

import io.micronaut.http.HttpStatus
import io.micronaut.http.exceptions.HttpStatusException

/**
 * Normalizes a client-supplied folder path into a prefix `P`:
 * empty/blank -> "" (root); otherwise a single trailing slash, no traversal, no empty segments.
 */
object FolderPath {
    fun normalize(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("/")) {
            throw HttpStatusException(HttpStatus.BAD_REQUEST, "Folder path must not start with '/'")
        }
        if (trimmed.contains("..")) {
            throw HttpStatusException(HttpStatus.BAD_REQUEST, "Folder path must not contain '..'")
        }
        val withSlash = if (trimmed.endsWith("/")) trimmed else "$trimmed/"
        if (withSlash.contains("//")) {
            throw HttpStatusException(HttpStatus.BAD_REQUEST, "Folder path must not contain empty segments")
        }
        return withSlash
    }

    fun likePrefix(p: String): String =
        p.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
}
