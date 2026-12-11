package io.smileinspector.cms.service

import io.micronaut.context.annotation.Requires
import io.micronaut.context.env.Environment
import io.micronaut.scheduling.annotation.Scheduled
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.cms.repository.PendingS3DeletionRepository
import jakarta.inject.Provider
import jakarta.inject.Singleton
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory

@Singleton
@Requires(notEnv = [Environment.TEST])
open class PendingS3DeletionWorker(
    private val pendingS3DeletionRepository: PendingS3DeletionRepository,
    private val storageService: StorageService,
    private val self: Provider<PendingS3DeletionWorker>,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @Scheduled(fixedDelay = "30s")
    open fun tick() = runBlocking {
        while (self.get().processBatch()) { }
    }

    @Transactional
    open suspend fun processBatch(): Boolean {
        val batch = pendingS3DeletionRepository.lockBatchForProcessing(BATCH_SIZE)
        if (batch.isEmpty()) return false
        return try {
            val (withRegion, withoutRegion) = batch.partition { it.region != null }
            if (withoutRegion.isNotEmpty()) {
                logger.warn("Skipping {} pending S3 deletions without region", withoutRegion.size)
            }

            val batchByRegion = withRegion.groupBy { it.region!! }
            for ((region, items) in batchByRegion) {
                storageService.deleteFiles(region, items.map { it.s3Key })
            }

            val deletedIds = withRegion.map { it.id }
            if (deletedIds.isNotEmpty()) {
                pendingS3DeletionRepository.deleteByIdIn(deletedIds)
                logger.info("Deleted {} pending S3 objects across {} region(s)", deletedIds.size, batchByRegion.size)
            }
            withRegion.isNotEmpty()
        } catch (e: Exception) {
            logger.warn("Failed to delete a batch of pending S3 objects, will retry next tick: ${e.message}", e)
            false
        }
    }

    companion object {
        const val BATCH_SIZE = 500
    }
}
