package com.example.phoneagent.core.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestBuildersTest {

    private val params = RequestParams(maxTokens = 800, temperature = null)
    private val image = ImagePayload("QUJD")
    private val visionReq = ModelRequest(
        system = "SYS",
        turns = listOf(ChatTurn(TurnRole.USER, "hello", listOf(image))),
        requireJson = true,
    )

    private fun body(b: BuiltRequest): JsonObject = Json.parseToJsonElement(b.body!!).jsonObject

    private fun openAi() = ProviderConfig(name = "o", protocol = ProtocolType.OPENAI, baseUrl = "https://a.com/v1", modelId = "m1")

    @Test
    fun openai_body_headers_and_image() {
        val b = RequestBuilders.build(openAi(), "sk-key", params, visionReq, stream = false)
        assertEquals("https://a.com/v1/chat/completions", b.url)
        assertEquals("Bearer sk-key", b.headers["Authorization"])
        val j = body(b)
        assertEquals("m1", j["model"]!!.jsonPrimitive.content)
        assertEquals(800, j["max_tokens"]!!.jsonPrimitive.content.toInt())
        assertFalse(j.containsKey("temperature"))
        assertFalse(j.containsKey("stream"))
        assertFalse(j.containsKey("response_format"))
        val messages = j["messages"]!!.jsonArray
        assertEquals("system", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
        val content = messages[1].jsonObject["content"]!!.jsonArray
        val imageUrl = content[0].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content
        assertEquals("data:image/jpeg;base64,QUJD", imageUrl)
        assertEquals("text", content[1].jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun openai_text_only_uses_string_content() {
        val req = ModelRequest(null, listOf(ChatTurn(TurnRole.USER, "hi")))
        val j = body(RequestBuilders.build(openAi(), null, params, req, false))
        assertEquals("hi", j["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content)
    }

    @Test
    fun openai_temperature_and_token_field_and_json_mode() {
        val cfg = openAi().copy(maxTokensField = MaxTokensField.MAX_COMPLETION_TOKENS, supportsJsonMode = true)
        val j = body(RequestBuilders.build(cfg, null, RequestParams(500, 0.2), visionReq, false))
        assertTrue(j.containsKey("max_completion_tokens"))
        assertFalse(j.containsKey("max_tokens"))
        assertEquals(0.2, j["temperature"]!!.jsonPrimitive.content.toDouble(), 1e-9)
        assertEquals("json_object", j["response_format"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun openai_stream_requests_usage() {
        val b = RequestBuilders.build(openAi(), null, params, visionReq, stream = true)
        val j = body(b)
        assertEquals("true", j["stream"]!!.jsonPrimitive.content)
        assertEquals("true", j["stream_options"]!!.jsonObject["include_usage"]!!.jsonPrimitive.content)
        assertEquals("text/event-stream", b.headers["Accept"])
    }

    @Test
    fun anthropic_body_and_headers() {
        val cfg = ProviderConfig(name = "a", protocol = ProtocolType.ANTHROPIC, modelId = "claude-x")
        val b = RequestBuilders.build(cfg, "k1", params, visionReq, false)
        assertEquals("https://api.anthropic.com/v1/messages", b.url)
        assertEquals("k1", b.headers["x-api-key"])
        assertEquals("2023-06-01", b.headers["anthropic-version"])
        val j = body(b)
        assertEquals("SYS", j["system"]!!.jsonPrimitive.content)
        assertEquals(800, j["max_tokens"]!!.jsonPrimitive.content.toInt())
        val blocks = j["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        assertEquals("image", blocks[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("QUJD", blocks[0].jsonObject["source"]!!.jsonObject["data"]!!.jsonPrimitive.content)
        assertEquals("text", blocks[1].jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun gemini_body_and_headers() {
        val cfg = ProviderConfig(name = "g", protocol = ProtocolType.GEMINI, modelId = "gemini-2.0-flash", supportsJsonMode = true)
        val b = RequestBuilders.build(cfg, "gk", RequestParams(300, 0.5), visionReq, false)
        assertEquals("gk", b.headers["x-goog-api-key"])
        val j = body(b)
        assertEquals("SYS", j["systemInstruction"]!!.jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        val parts = j["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
        assertEquals("QUJD", parts[0].jsonObject["inline_data"]!!.jsonObject["data"]!!.jsonPrimitive.content)
        val gen = j["generationConfig"]!!.jsonObject
        assertEquals(300, gen["maxOutputTokens"]!!.jsonPrimitive.content.toInt())
        assertEquals("application/json", gen["responseMimeType"]!!.jsonPrimitive.content)
        assertFalse(j.containsKey("model"))
    }

    @Test
    fun ollama_body() {
        val cfg = ProviderConfig(name = "o", protocol = ProtocolType.OLLAMA, baseUrl = "http://192.168.1.2:11434", modelId = "llava")
        val b = RequestBuilders.build(cfg, null, params, visionReq, stream = false)
        assertNull(b.headers["Authorization"])
        val j = body(b)
        assertEquals("false", j["stream"]!!.jsonPrimitive.content)
        val user = j["messages"]!!.jsonArray[1].jsonObject
        assertEquals("QUJD", user["images"]!!.jsonArray[0].jsonPrimitive.content)
        assertEquals(800, j["options"]!!.jsonObject["num_predict"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun extra_body_is_deep_merged_and_reserved_keys_are_ignored() {
        val cfg = openAi().copy(
            extraBodyJson = """{"enable_thinking":false,"model":"hack","messages":[],"extra":{"a":1}}""",
        )
        val b = RequestBuilders.build(cfg, null, params, visionReq, false)
        val j = body(b)
        assertEquals("m1", j["model"]!!.jsonPrimitive.content)
        assertEquals("false", j["enable_thinking"]!!.jsonPrimitive.content)
        assertEquals(1, j["extra"]!!.jsonObject["a"]!!.jsonPrimitive.content.toInt())
        assertEquals(listOf("model", "messages"), b.ignoredBodyPaths)
        assertTrue(j["messages"] is JsonArray)
    }

    @Test
    fun gemini_nested_reserved_path_is_protected_but_siblings_merge() {
        val cfg = ProviderConfig(
            name = "g", protocol = ProtocolType.GEMINI, modelId = "m",
            extraBodyJson = """{"generationConfig":{"temperature":9,"thinkingConfig":{"thinkingBudget":0}}}""",
        )
        val b = RequestBuilders.build(cfg, null, RequestParams(100, 0.3), visionReq, false)
        val gen = body(b)["generationConfig"]!!.jsonObject
        assertEquals(0.3, gen["temperature"]!!.jsonPrimitive.content.toDouble(), 1e-9)
        assertNotNull(gen["thinkingConfig"])
        assertEquals(listOf("generationConfig.temperature"), b.ignoredBodyPaths)
    }

    @Test
    fun invalid_extra_json_is_a_config_error() {
        val cfg = openAi().copy(extraBodyJson = "[1,2]")
        try {
            RequestBuilders.build(cfg, null, params, visionReq, false)
            throw AssertionError("应当抛出 ModelException")
        } catch (e: ModelException) {
            assertEquals(ModelErrorKind.BAD_CONFIG, e.error.kind)
        }
    }

    @Test
    fun extra_headers_are_added() {
        val cfg = openAi().copy(extraHeadersJson = """{"X-Foo":"bar","X-Num":3}""")
        val b = RequestBuilders.build(cfg, null, params, visionReq, false)
        assertEquals("bar", b.headers["X-Foo"])
        assertEquals("3", b.headers["X-Num"])
    }
}
