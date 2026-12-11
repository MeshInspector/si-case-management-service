package io.smileinspector.cms.config

import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class PostgresTestContainer {
    companion object {
        private val containerCounter = AtomicInteger(0)
        private val containers = ConcurrentHashMap<String, PostgreSQLContainer<Nothing>>()
    }

    private val containerId = containerCounter.incrementAndGet().toString()

    val instance: PostgreSQLContainer<Nothing> by lazy {
        containers.computeIfAbsent(containerId) { _ ->
            PostgreSQLContainer<Nothing>(DockerImageName.parse("postgres:15-alpine")).apply {
                withDatabaseName("cms_test")
                withUsername("db_user")
                withPassword("db_password")
                withReuse(false) // Disable reuse to ensure each test gets a fresh container
            }
        }
    }

    fun start(): Map<String, String> {
        if (!instance.isRunning) {
            instance.start()
        }

        // Use unique system property names for each container
        val prefix = "datasources.default"
        System.setProperty("$prefix.url", instance.jdbcUrl)
        System.setProperty("$prefix.username", instance.username)
        System.setProperty("$prefix.password", instance.password)
        System.setProperty("$prefix.driver-class-name", "org.postgresql.Driver")

        return mapOf("jdbcUrl" to instance.jdbcUrl, "username" to instance.username, "password" to instance.password)
    }
}
