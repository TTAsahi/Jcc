package com.example.phoneagent.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class UrlResolverTest {

    private fun openAi(base: String, chatPath: String = "") =
        ProviderConfig(name = "t", protocol = ProtocolType.OPENAI, baseUrl = base, chatPath = chatPath, modelId = "m")

    @Test
    fun plain_host_with_default_path() {
        assertEquals("https://a.com/chat/completions", UrlResolver.chatUrl(openAi("https://a.com")))
    }

    @Test
    fun base_with_v1_with_and_without_trailing_slash() {
        assertEquals("https://a.com/v1/chat/completions", UrlResolver.chatUrl(openAi("https://a.com/v1")))
        assertEquals("https://a.com/v1/chat/completions", UrlResolver.chatUrl(openAi("https://a.com/v1/")))
    }

    @Test
    fun surrounding_whitespace_is_trimmed() {
        assertEquals("https://a.com/v1/chat/completions", UrlResolver.chatUrl(openAi("  https://a.com/v1/  ")))
    }

    @Test
    fun overlapping_v1_is_not_duplicated() {
        val c = openAi("https://a.com/v1", "/v1/chat/completions")
        assertEquals("https://a.com/v1/chat/completions", UrlResolver.chatUrl(c))
    }

    @Test
    fun zhipu_and_doubao_prefixes() {
        assertEquals(
            "https://open.bigmodel.cn/api/paas/v4/chat/completions",
            UrlResolver.chatUrl(openAi("https://open.bigmodel.cn/api/paas/v4")),
        )
        assertEquals(
            "https://ark.cn-beijing.volces.com/api/v3/chat/completions",
            UrlResolver.chatUrl(openAi("https://ark.cn-beijing.volces.com/api/v3")),
        )
    }

    @Test
    fun full_url_chat_path_is_used_as_is() {
        val c = openAi("https://ignored.com/v1", "https://b.com/custom/endpoint")
        assertEquals("https://b.com/custom/endpoint", UrlResolver.chatUrl(c))
    }

    @Test
    fun custom_relative_chat_path() {
        assertEquals("https://a.com/v1/custom", UrlResolver.chatUrl(openAi("https://a.com/v1", "/custom")))
    }

    @Test
    fun models_url_uses_the_same_rule() {
        assertEquals("https://a.com/v1/models", UrlResolver.modelsUrl(openAi("https://a.com/v1")))
        assertEquals("https://a.com/models", UrlResolver.modelsUrl(openAi("https://a.com/")))
    }

    @Test
    fun anthropic_defaults_and_v1_dedupe() {
        val base = ProviderConfig(name = "a", protocol = ProtocolType.ANTHROPIC, modelId = "claude")
        assertEquals("https://api.anthropic.com/v1/messages", UrlResolver.chatUrl(base))
        assertEquals(
            "https://proxy.example.com/v1/messages",
            UrlResolver.chatUrl(base.copy(baseUrl = "https://proxy.example.com/v1")),
        )
    }

    @Test
    fun gemini_defaults_model_substitution_and_v1beta_dedupe() {
        val base = ProviderConfig(name = "g", protocol = ProtocolType.GEMINI, modelId = "gemini-2.0-flash")
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent",
            UrlResolver.chatUrl(base),
        )
        assertEquals(
            "https://proxy.example.com/v1beta/models/gemini-2.0-flash:generateContent",
            UrlResolver.chatUrl(base.copy(baseUrl = "https://proxy.example.com/v1beta")),
        )
    }

    @Test
    fun gemini_stream_url_uses_sse() {
        val base = ProviderConfig(name = "g", protocol = ProtocolType.GEMINI, modelId = "gemini-2.0-flash")
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:streamGenerateContent?alt=sse",
            UrlResolver.streamUrl(base),
        )
    }

    @Test
    fun non_gemini_stream_url_equals_chat_url() {
        val c = openAi("https://a.com/v1")
        assertEquals(UrlResolver.chatUrl(c), UrlResolver.streamUrl(c))
    }

    @Test
    fun ollama_lan_address_with_port() {
        val c = ProviderConfig(name = "o", protocol = ProtocolType.OLLAMA, baseUrl = "http://192.168.1.5:11434", modelId = "llava")
        assertEquals("http://192.168.1.5:11434/api/chat", UrlResolver.chatUrl(c))
        assertEquals("http://192.168.1.5:11434/api/tags", UrlResolver.modelsUrl(c))
    }

    @Test
    fun probe_candidates_toggle_v1() {
        assertEquals(listOf("https://a.com/v1"), UrlResolver.probeBaseCandidates("https://a.com"))
        assertEquals(listOf("https://a.com"), UrlResolver.probeBaseCandidates("https://a.com/v1/"))
    }

    @Test
    fun validation_messages() {
        assertNotNull(UrlResolver.validate(openAi("")))
        assertNotNull(UrlResolver.validate(openAi("a.com")))
        assertNotNull(UrlResolver.validate(ProviderConfig(name = "x", baseUrl = "https://a.com", modelId = "")))
        assertNull(UrlResolver.validate(openAi("https://a.com")))
        assertNull(UrlResolver.validate(ProviderConfig(name = "a", protocol = ProtocolType.ANTHROPIC, modelId = "m")))
    }
}
