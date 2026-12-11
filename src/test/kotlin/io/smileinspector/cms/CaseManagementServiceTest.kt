package io.smileinspector.cms

import io.micronaut.runtime.EmbeddedApplication
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment

@MicronautTest(environments = [Environment.TEST])
class CaseManagementServiceTest(private val application: EmbeddedApplication<*>) : StringSpec({
    "server is running" {
        application.isRunning shouldBe true
    }
})
