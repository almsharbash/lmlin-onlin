package com.lmline.app

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class LmlineMessagingApiTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After fun tearDown() {
        server.shutdown()
    }

    @Test fun sendMessageUsesBearerTokenAndParsesResponse() {
        server.enqueue(MockResponse().setResponseCode(201).setBody(
            """{"id":"m1","conversationId":"00000000-0000-4000-8000-000000000001","senderId":"u1","clientMessageId":"00000000-0000-4000-8000-000000000002","body":"Hello","createdAt":"2026-12-22T10:00:00Z"}"""
        ))
        val api = LmlineMessagingApi(server.url("/").toString(), { "test-token" })
        val result = api.sendMessage("00000000-0000-4000-8000-000000000001", "00000000-0000-4000-8000-000000000002", "Hello")
        val request = server.takeRequest()
        assertEquals("Bearer test-token", request.getHeader("Authorization"))
        assertEquals("POST", request.method)
        assertEquals("m1", result.id)
        assertEquals("Hello", result.body)
    }

    @Test fun missingTokenIsRejectedBeforeNetworkRequest() {
        val api = LmlineMessagingApi(server.url("/").toString(), { null })
        val error = assertThrows(ApiException::class.java) {
            api.getMessages("00000000-0000-4000-8000-000000000001")
        }
        assertEquals(401, error.statusCode)
        assertEquals(0, server.requestCount)
    }

    @Test fun serverErrorsPreserveStructuredErrorCode() {
        server.enqueue(MockResponse().setResponseCode(409).setBody(
            """{"error":{"code":"IDEMPOTENCY_CONFLICT","message":"Message id was reused"}}"""
        ))
        val api = LmlineMessagingApi(server.url("/").toString(), { "test-token" })
        val error = assertThrows(ApiException::class.java) {
            api.sendMessage("00000000-0000-4000-8000-000000000001", "00000000-0000-4000-8000-000000000003", "different body")
        }
        assertEquals(409, error.statusCode)
        assertEquals("IDEMPOTENCY_CONFLICT", error.code)
    }

    @Test fun rejectsNonHttpsProductionBaseUrl() {
        assertThrows(IllegalArgumentException::class.java) {
            LmlineMessagingApi("http://example.com", { "token" })
        }
    }
}
