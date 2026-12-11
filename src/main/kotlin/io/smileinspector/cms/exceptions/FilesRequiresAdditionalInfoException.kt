package io.smileinspector.cms.exceptions

class FilesRequiresAdditionalInfoException(val keys: List<String>) : Exception("Files requires additional info")