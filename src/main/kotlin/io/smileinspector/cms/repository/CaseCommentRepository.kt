package io.smileinspector.cms.repository

import io.micronaut.data.annotation.Join
import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.Page
import io.micronaut.data.model.Pageable
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.kotlin.CoroutinePageableCrudRepository
import io.smileinspector.cms.entity.CaseComment
import java.util.Optional
import java.util.UUID

@JdbcRepository(dialect = Dialect.POSTGRES)
interface CaseCommentRepository : CoroutinePageableCrudRepository<CaseComment, Long> {
    @Join(value = "case", type = Join.Type.FETCH)
    suspend fun findAllByCaseId(caseId: Long, pageable: Pageable): Page<CaseComment>

    @Join(value = "case", type = Join.Type.FETCH)
    @Join(value = "commentTags", type = Join.Type.LEFT_FETCH)
    suspend fun findAllByCaseCode(caseCode: String, pageable: Pageable): Page<CaseComment>

    @Join(value = "case", type = Join.Type.FETCH)
    @Join(value = "commentTags", type = Join.Type.LEFT_FETCH)
    suspend fun findByUid(uid: UUID): Optional<CaseComment>

    suspend fun saveAll(comments: List<CaseComment>): List<CaseComment>
}
