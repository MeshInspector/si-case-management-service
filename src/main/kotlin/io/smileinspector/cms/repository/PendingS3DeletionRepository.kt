package io.smileinspector.cms.repository

import io.micronaut.data.annotation.Query
import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.kotlin.CoroutineCrudRepository
import io.smileinspector.cms.entity.PendingS3Deletion

@JdbcRepository(dialect = Dialect.POSTGRES)
interface PendingS3DeletionRepository : CoroutineCrudRepository<PendingS3Deletion, Long> {

    @Query("""
        SELECT * FROM pending_s3_deletion
         ORDER BY created_at ASC
         LIMIT :limit
         FOR UPDATE SKIP LOCKED
    """)
    suspend fun lockBatchForProcessing(limit: Int): List<PendingS3Deletion>

    suspend fun deleteByIdIn(ids: Collection<Long>)
}
