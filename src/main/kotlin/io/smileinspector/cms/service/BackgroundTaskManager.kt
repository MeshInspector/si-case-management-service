package io.smileinspector.cms.service

import io.micronaut.scheduling.TaskExecutors
import jakarta.inject.Named
import jakarta.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.util.concurrent.ExecutorService
import kotlin.coroutines.CoroutineContext

@Singleton
class BackgroundTaskManager(
    @param:Named(TaskExecutors.IO) private val ioExecutor: ExecutorService
) : CoroutineScope {
    private val logger = LoggerFactory.getLogger(this::class.java)

    private val dispatcher = ioExecutor.asCoroutineDispatcher()
    private val supervisor = SupervisorJob()
    override val coroutineContext: CoroutineContext = dispatcher + supervisor

    fun runBackground(task: suspend CoroutineScope.() -> Unit) {
        launch {
            try {
                task()
            } catch (e: Exception) {
                logger.error("Error running background task", e)
            }
        }
    }
}