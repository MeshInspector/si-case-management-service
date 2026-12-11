package io.smileinspector.cms

import io.kotest.core.spec.style.StringSpec
import io.kotest.extensions.testcontainers.perTest
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.micronaut.context.env.Environment
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.smileinspector.cms.config.PostgresTestContainer

@MicronautTest(transactional = false, environments = [Environment.TEST])
class DatabaseConnectionTest : StringSpec() {

    companion object {
        private val postgres = PostgresTestContainer()
        private val credentials: Map<String, String> = postgres.start()
    }

    init {
        register(postgres.instance.perTest())

        "verifies database connection properties" {
            val re = ".*localhost:(\\d+)/.*".toRegex()
            val url = System.getProperty("datasources.default.url").replace(re, "")
            val username = System.getProperty("datasources.default.username")
            val password = System.getProperty("datasources.default.password")

            val credUrl = credentials["jdbcUrl"]?.replace(re, "")
            // omit port from db url cuz App Test instance connects to a random psql Testcontainers' instance
            url shouldContain credUrl!!
            username shouldBe credentials["username"]
            password shouldBe credentials["password"]
        }
    }
}
