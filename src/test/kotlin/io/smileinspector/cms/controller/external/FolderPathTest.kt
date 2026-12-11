package io.smileinspector.cms.controller.external

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.micronaut.http.exceptions.HttpStatusException

class FolderPathTest : DescribeSpec({
    describe("FolderPath.normalize") {
        it("maps null/blank to root") {
            FolderPath.normalize(null) shouldBe ""
            FolderPath.normalize("   ") shouldBe ""
        }
        it("adds a single trailing slash") {
            FolderPath.normalize("contracts") shouldBe "contracts/"
            FolderPath.normalize("contracts/legal") shouldBe "contracts/legal/"
            FolderPath.normalize("contracts/") shouldBe "contracts/"
        }
        it("rejects traversal, leading slash and empty segments") {
            shouldThrow<HttpStatusException> { FolderPath.normalize("/contracts") }
            shouldThrow<HttpStatusException> { FolderPath.normalize("../secret") }
            shouldThrow<HttpStatusException> { FolderPath.normalize("a//b") }
        }
    }
})
