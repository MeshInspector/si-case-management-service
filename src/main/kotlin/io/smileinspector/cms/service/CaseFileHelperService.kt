package io.smileinspector.cms.service

import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.cms.entity.CaseFile
import io.smileinspector.cms.repository.CaseFileRepository
import jakarta.inject.Singleton

@Singleton
open class CaseFileHelperService(
    private val caseFileRepository: CaseFileRepository,
    ) {

    @Transactional
    open suspend fun updateCaseFiles(filesToUpdate: List<CaseFile>) {
        caseFileRepository.updateAll(filesToUpdate)
    }
}