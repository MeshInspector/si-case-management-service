package io.smileinspector.cms.service

import io.micronaut.core.annotation.NonNull
import io.micronaut.core.annotation.Nullable
import io.micronaut.core.convert.ConversionContext
import io.micronaut.data.model.runtime.convert.AttributeConverter
import io.smileinspector.cms.entity.CaseFileStatus
import jakarta.inject.Singleton

@Singleton
class CaseFileStatusConverterService : AttributeConverter<CaseFileStatus, String> {
    override fun convertToEntityValue(
        persistedValue: @Nullable String?,
        context: @NonNull ConversionContext?
    ): @Nullable CaseFileStatus? = persistedValue?.let { CaseFileStatus.valueOf(it) }

    override fun convertToPersistedValue(
        entityValue: @Nullable CaseFileStatus?,
        context: @NonNull ConversionContext?
    ): @Nullable String? = entityValue?.status
}
