package io.smileinspector.cms.repository

import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.kotlin.CoroutineCrudRepository
import io.smileinspector.cms.entity.CommentTag

@JdbcRepository(dialect = Dialect.POSTGRES)
interface CommentTagRepository : CoroutineCrudRepository<CommentTag, Long> {

    fun findByCommentId(commentId: Long): List<CommentTag>

}
