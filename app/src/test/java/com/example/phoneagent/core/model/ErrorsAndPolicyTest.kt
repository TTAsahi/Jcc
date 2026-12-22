package com.example.phoneagent.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class ErrorTranslatorTest {

    private val url = "https://a.com/v1/chat/completions"

    @Test
    fun http_status_mapping() {
        assertEquals(ModelErrorKind.UNAUTHORIZED, ErrorTranslator.fromHttp(401, "{}", url, null).kind)
        assertEquals(ModelErrorKind.UNAUTHORIZED, ErrorTranslator.fromHttp(403, "{}", url, null).kind)
        assertEquals(ModelErrorKind.NOT_FOUND, ErrorTranslator.fromHttp(404, "{}", url, null).kind)
        assertEquals(ModelErrorKind.METHOD_NOT_ALLOWED, ErrorTranslator.fromHttp(405, "{}", url, null).kind)
        assertEquals(ModelErrorKind.RATE_LIMITED, ErrorTranslator.fromHttp(429, "{}", url, null).kind)
        assertEquals(ModelErrorKind.HTTP_ERROR, ErrorTranslator.fromHttp(500, "{}", url, null).kind)
    }

    @Test
    fun http_400_about_images_suggests_disabling_vision() {
        val e = ErrorTranslator.fromHttp(400, """{"error":"image input is not supported"}""", url, null)
        assertEquals(ModelErrorKind.IMAGE_UNSUPPORTED, e.kind)
        assertTrue(e.message.contains("支持图片输入"))
        assertEquals(ModelErrorKind.HTTP_ERROR, ErrorTranslator.fromHttp(400, """{"error":"bad param"}""", url, null).kind)
    }

    @Test
    fun html_body_means_not_an_api_endpoint() {
        val e = ErrorTranslator.fromHttp(200, "<!DOCTYPE html><html><body>hi</body></html>", url, null)
        assertEquals(ModelErrorKind.HTML_RESPONSE, e.kind)
        assertTrue(ErrorTranslator.looksLikeHtml("  <html lang=en>"))
        assertFalse(ErrorTranslator.looksLikeHtml("""{"a":1}"""))
    }

    @Test
    fun message_contains_url_status_and_a_redacted_snippet() {
        val e = ErrorTranslator.fromHttp(401, """{"error":"bad key sk-SECRET123"}""", "$url?key=sk-SECRET123", "sk-SECRET123")
        assertTrue(e.message.contains("https://a.com/v1/chat/completions"))
        assertTrue(e.message.contains("401"))
        assertFalse(e.message.contains("sk-SECRET123"))
        assertEquals("http_401", e.typeTag)
    }

    @Test
    fun snippet_is_limited_to_200_chars() {
        val e = ErrorTranslator.fromHttp(500, "x".repeat(500), url, null)
        assertFalse(e.message.contains("x".repeat(201)))
        assertTrue(e.message.contains("x".repeat(200)))
    }

    @Test
    fun throwable_mapping() {
        assertEquals(
            ModelErrorKind.NO_NETWORK_PERMISSION,
            ErrorTranslator.fromThrowable(SocketException("socket failed: EPERM (Operation not permitted)"), url, null).kind,
        )
        assertEquals(ModelErrorKind.UNKNOWN_HOST, ErrorTranslator.fromThrowable(UnknownHostException("a.com"), url, null).kind)
        assertEquals(ModelErrorKind.TLS_ERROR, ErrorTranslator.fromThrowable(SSLHandshakeException("bad cert"), url, null).kind)
        assertEquals(ModelErrorKind.TIMEOUT, ErrorTranslator.fromThrowable(SocketTimeoutException("timeout"), url, null).kind)
        assertEquals(
            ModelErrorKind.CLEARTEXT_BLOCKED,
            ErrorTranslator.fromThrowable(IOException("Cleartext HTTP traffic to a.com not permitted"), url, null).kind,
        )
        assertEquals(ModelErrorKind.NETWORK, ErrorTranslator.fromThrowable(IOException("boom"), url, null).kind)
        assertEquals(ModelErrorKind.UNKNOWN, ErrorTranslator.fromThrowable(IllegalStateException("x"), url, null).kind)
    }

    @Test
    fun eperm_message_points_at_manifest_and_system_network_control() {
        val e = ErrorTranslator.fromThrowable(SocketException("socket failed: EPERM"), url, null)
        assertTrue(e.message.contains("INTERNET"))
        assertTrue(e.message.contains("联网控制"))
    }

    @Test
    fun type_tags() {
        assertEquals("timeout", ModelError(ModelErrorKind.TIMEOUT, "m").typeTag)
        assertEquals("parse_error", ModelError(ModelErrorKind.PARSE_ERROR, "m").typeTag)
        assertEquals("deadline_miss", ModelError(ModelErrorKind.DEADLINE_MISS, "m").typeTag)
        assertEquals("http_429", ModelError(ModelErrorKind.RATE_LIMITED, "m", httpStatus = 429).typeTag)
        assertEquals("unknown_host", ModelError(ModelErrorKind.UNKNOWN_HOST, "m").typeTag)
    }
}

class RedactorTest {

    @Test
    fun exact_key_bearer_and_key_value_patterns_are_masked() {
        val text = """Authorization: Bearer abc.def-123 and x-api-key: "zzz999" and plain sk-LIVEKEY1"""
        val out = Redactor.redact(text, "sk-LIVEKEY1")
        assertFalse(out.contains("abc.def-123"))
        assertFalse(out.contains("zzz999"))
        assertFalse(out.contains("sk-LIVEKEY1"))
    }

    @Test
    fun url_query_keys_are_masked() {
        val out = Redactor.redactUrl("https://x.com/a?alt=sse&key=AIzaSECRET&b=1", null)
        assertFalse(out.contains("AIzaSECRET"))
        assertTrue(out.contains("alt=sse"))
        assertTrue(out.contains("b=1"))
    }

    @Test
    fun short_keys_are_not_blindly_replaced() {
        assertEquals("a b c", Redactor.redact("a b c", "b"))
    }

    @Test
    fun token_counts_are_left_alone() {
        val s = """{"max_tokens": 800, "total_tokens": 12}"""
        assertEquals(s, Redactor.redact(s, null))
    }
}

class CleartextPolicyTest {

    @Test
    fun https_is_always_allowed() {
        assertNull(CleartextPolicy.check("https://example.com/v1", ProtocolType.OPENAI, false))
    }

    @Test
    fun public_http_needs_the_setting() {
        assertNotNull(CleartextPolicy.check("http://example.com/v1", ProtocolType.OPENAI, false))
        assertNull(CleartextPolicy.check("http://example.com/v1", ProtocolType.OPENAI, true))
    }

    @Test
    fun ollama_and_lan_addresses_are_allowed() {
        assertNull(CleartextPolicy.check("http://example.com/api/chat", ProtocolType.OLLAMA, false))
        assertNull(CleartextPolicy.check("http://192.168.1.5:11434/v1", ProtocolType.OPENAI, false))
        assertNull(CleartextPolicy.check("http://10.0.0.2/v1", ProtocolType.OPENAI, false))
        assertNull(CleartextPolicy.check("http://172.20.1.1/v1", ProtocolType.OPENAI, false))
        assertNull(CleartextPolicy.check("http://localhost:8080/v1", ProtocolType.OPENAI, false))
    }

    @Test
    fun look_alike_public_addresses_are_not_private() {
        assertFalse(CleartextPolicy.isPrivateHost("172.32.0.1"))
        assertFalse(CleartextPolicy.isPrivateHost("192.169.0.1"))
        assertFalse(CleartextPolicy.isPrivateHost("8.8.8.8"))
    }
}

class RetryAndCostTest {

    @Test
    fun retry_only_for_429_and_5xx_up_to_two_times() {
        assertTrue(RetryPolicy.shouldRetry(429, 0))
        assertTrue(RetryPolicy.shouldRetry(503, 1))
        assertFalse(RetryPolicy.shouldRetry(503, 2))
        assertFalse(RetryPolicy.shouldRetry(400, 0))
        assertFalse(RetryPolicy.shouldRetry(404, 0))
    }

    @Test
    fun backoff_is_exponential() {
        assertEquals(1000L, RetryPolicy.backoffMs(0))
        assertEquals(2000L, RetryPolicy.backoffMs(1))
    }

    @Test
    fun cost_is_computed_per_million_tokens() {
        val c = CostCalculator.cost(Usage(1_000_000, 500_000, null), 2.0, 8.0)
        assertEquals(6.0, c!!, 1e-9)
    }

    @Test
    fun missing_usage_or_price_gives_null_not_zero() {
        assertNull(CostCalculator.cost(null, 2.0, 8.0))
        assertNull(CostCalculator.cost(Usage(10, null, null), 2.0, 8.0))
        assertNull(CostCalculator.cost(Usage(10, 10, null), null, 8.0))
    }
}
