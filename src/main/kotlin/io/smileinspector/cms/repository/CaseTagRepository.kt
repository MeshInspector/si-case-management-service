package io.smileinspector.cms.repository

import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.kotlin.CoroutineCrudRepository
import io.smileinspector.cms.entity.CaseTag

@JdbcRepository(dialect = Dialect.POSTGRES)
interface CaseTagRepository : CoroutineCrudRepository<CaseTag, Long> {

    suspend fun findByCaseId(caseId: Long): List<CaseTag>

    suspend fun findByCaseIdIn(caseIds: Collection<Long>): List<CaseTag>

    suspend fun findByCaseIdAndNameText(caseId: Long, nameText: String): CaseTag?
}
