package io.smileinspector.cms.controller

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.micronaut.http.HttpStatus
import java.lang.IllegalAccessException
import java.lang.IllegalArgumentException

class GlobalExceptionHandlerTest : StringSpec({
    "should handle IllegalAccessException" {
        // given
        val handler = GlobalExceptionHandler()
        val exception = IllegalAccessException("Custom forbidden message")

        // when
        val response = handler.handleIllegalAccess(exception)

        // then
        response.status shouldBe HttpStatus.FORBIDDEN
        response.body() shouldNotBe null
        response.body()!!["error"] shouldBe "Forbidden"
        response.body()!!["message"] shouldBe "Custom forbidden message"
    }

    "should handle IllegalAccessException with null message" {
        // given
        val handler = GlobalExceptionHandler()
        val exception = IllegalAccessException()

        // when
        val response = handler.handleIllegalAccess(exception)

        // then
        response.status shouldBe HttpStatus.FORBIDDEN
        response.body() shouldNotBe null
        response.body()!!["error"] shouldBe "Forbidden"
        response.body()!!["message"] shouldBe "You do not have permission to perform this action"
    }

    "should handle IllegalArgumentException" {
        // given
        val handler = GlobalExceptionHandler()
        val exception = IllegalArgumentException("Invalid parameter")

        // when
        val response = handler.handleIllegalArgumentException(exception)

        // then
        response.status shouldBe HttpStatus.BAD_REQUEST
        response.body() shouldNotBe null
        response.body()!!["error"] shouldBe "Bad Request"
        response.body()!!["message"] shouldBe "Invalid parameter"
    }
})
