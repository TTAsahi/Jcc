package com.example.phoneagent.core.model

import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.addJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponseParsersTest {

    @Test
    fun openai_text_and_usage_with_reasoning() {
        val body = buildJsonObject {
            putJsonArray("choices") {
                addJsonObject { putJsonObject("message") { put("content", "你好") } }
            }
            putJsonObject("usage") {
                put("prompt_tokens", 100)
                put("completion_tokens", 50)
                putJsonObject("completion_tokens_details") { put("reasoning_tokens", 30) }
            }
        }.toString()
        val r = ResponseParsers.parse(ProtocolType.OPENAI, body)
        assertEquals("你好", r.text)
        assertEquals(Usage(100, 50, 30), r.usage)
    }

    @Test
    fun openai_missing_usage_stays_null() {
        val body = buildJsonObject {
            putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content", "x") } } }
        }.toString()
        assertNull(ResponseParsers.parse(ProtocolType.OPENAI, body).usage)
    }

    @Test
    fun openai_content_array_is_joined() {
        val body = buildJsonObject {
            putJsonArray("choices") {
                addJsonObject {
                    putJsonObject("message") {
                        putJsonArray("content") {
                            addJsonObject { put("type", "text"); put("text", "a") }
                            addJsonObject { put("type", "text"); put("text", "b") }
                        }
                    }
                }
            }
        }.toString()
        assertEquals("ab", ResponseParsers.parse(ProtocolType.OPENAI, body).text)
    }

    @Test
    fun anthropic_skips_non_text_blocks() {
        val body = buildJsonObject {
            putJsonArray("content") {
                addJsonObject { put("type", "thinking"); put("thinking", "hmm") }
                addJsonObject { put("type", "text"); put("text", "答案") }
            }
            putJsonObject("usage") { put("input_tokens", 10); put("output_tokens", 5) }
        }.toString()
        val r = ResponseParsers.parse(ProtocolType.ANTHROPIC, body)
        assertEquals("答案", r.text)
        assertEquals(Usage(10, 5, null), r.usage)
    }

    @Test
    fun gemini_thoughts_are_excluded_from_text_but_counted_in_output() {
        val body = buildJsonObject {
            putJsonArray("candidates") {
                addJsonObject {
                    putJsonObject("content") {
                        putJsonArray("parts") {
                            addJsonObject { put("text", "想一想"); put("thought", true) }
                            addJsonObject { put("text", "结果") }
                        }
                    }
                }
            }
            putJsonObject("usageMetadata") {
                put("promptTokenCount", 20)
                put("candidatesTokenCount", 10)
                put("thoughtsTokenCount", 40)
            }
        }.toString()
        val r = ResponseParsers.parse(ProtocolType.GEMINI, body)
        assertEquals("结果", r.text)
        assertEquals(Usage(20, 50, 40), r.usage)
    }

    @Test
    fun ollama_counts() {
        val body = buildJsonObject {
            putJsonObject("message") { put("content", "ok") }
            put("prompt_eval_count", 7)
            put("eval_count", 3)
        }.toString()
        val r = ResponseParsers.parse(ProtocolType.OLLAMA, body)
        assertEquals("ok", r.text)
        assertEquals(Usage(7, 3, null), r.usage)
    }

    @Test
    fun non_json_body_is_a_bad_response() {
        try {
            ResponseParsers.parse(ProtocolType.OPENAI, "not json", "https://a.com/x", null)
            throw AssertionError("应当抛出 ModelException")
        } catch (e: ModelException) {
            assertEquals(ModelErrorKind.BAD_RESPONSE, e.error.kind)
        }
    }

    @Test
    fun error_object_without_choices_is_an_api_error() {
        val body = buildJsonObject { putJsonObject("error") { put("message", "额度不足") } }.toString()
        try {
            ResponseParsers.parse(ProtocolType.OPENAI, body)
            throw AssertionError("应当抛出 ModelException")
        } catch (e: ModelException) {
            assertEquals(ModelErrorKind.API_ERROR, e.error.kind)
            assertTrue(e.error.message.contains("额度不足"))
        }
    }

    @Test
    fun model_lists() {
        val openai = buildJsonObject {
            putJsonArray("data") { addJsonObject { put("id", "b") }; addJsonObject { put("id", "a") } }
        }.toString()
        assertEquals(listOf("a", "b"), ModelListParser.parse(ProtocolType.OPENAI, openai))
        val gemini = buildJsonObject {
            putJsonArray("models") { addJsonObject { put("name", "models/gemini-x") } }
        }.toString()
        assertEquals(listOf("gemini-x"), ModelListParser.parse(ProtocolType.GEMINI, gemini))
        val ollama = buildJsonObject {
            putJsonArray("models") { addJsonObject { put("name", "llava:7b") } }
        }.toString()
        assertEquals(listOf("llava:7b"), ModelListParser.parse(ProtocolType.OLLAMA, ollama))
        assertEquals(emptyList<String>(), ModelListParser.parse(ProtocolType.OPENAI, "garbage"))
    }
}

class StreamDecodersTest {

    private fun feedAll(p: ProtocolType, lines: List<String>): List<StreamEvent> {
        val d = StreamDecoders.create(p)
        return lines.flatMap { d.feed(it) }
    }

    @Test
    fun openai_text_then_usage_and_done() {
        val events = feedAll(
            ProtocolType.OPENAI,
            listOf(
                """data: {"choices":[{"delta":{"content":"你"}}]}""",
                "",
                """data: {"choices":[{"delta":{"content":"好"}}]}""",
                """data: {"choices":[],"usage":{"prompt_tokens":5,"completion_tokens":2}}""",
                "data: [DONE]",
            ),
        )
        assertEquals(
            listOf(StreamEvent.Text("你"), StreamEvent.Text("好"), StreamEvent.UsageUpdate(Usage(5, 2, null))),
            events,
        )
    }

    @Test
    fun anthropic_usage_is_assembled_from_start_and_delta() {
        val events = feedAll(
            ProtocolType.ANTHROPIC,
            listOf(
                "event: message_start",
                """data: {"type":"message_start","message":{"usage":{"input_tokens":12,"output_tokens":1}}}""",
                """data: {"type":"content_block_delta","delta":{"type":"text_delta","text":"hi"}}""",
                """data: {"type":"message_delta","usage":{"output_tokens":9}}""",
                """data: {"type":"message_stop"}""",
            ),
        )
        assertEquals(StreamEvent.Text("hi"), events[1])
        assertEquals(StreamEvent.UsageUpdate(Usage(12, 9, null)), events.last())
    }

    @Test
    fun gemini_chunks() {
        val events = feedAll(
            ProtocolType.GEMINI,
            listOf(
                """data: {"candidates":[{"content":{"parts":[{"text":"ab"}]}}]}""",
                """data: {"candidates":[{"content":{"parts":[{"text":"cd"}]}}],"usageMetadata":{"promptTokenCount":3,"candidatesTokenCount":4}}""",
            ),
        )
        assertEquals(StreamEvent.Text("ab"), events[0])
        assertEquals(StreamEvent.Text("cd"), events[1])
        assertEquals(StreamEvent.UsageUpdate(Usage(3, 4, null)), events[2])
    }

    @Test
    fun ollama_ndjson() {
        val events = feedAll(
            ProtocolType.OLLAMA,
            listOf(
                """{"message":{"content":"he"},"done":false}""",
                """{"message":{"content":"y"},"done":false}""",
                """{"message":{"content":""},"done":true,"prompt_eval_count":8,"eval_count":2}""",
            ),
        )
        assertEquals(
            listOf(StreamEvent.Text("he"), StreamEvent.Text("y"), StreamEvent.UsageUpdate(Usage(8, 2, null))),
            events,
        )
    }

    @Test
    fun malformed_data_line_is_reported_not_swallowed() {
        try {
            feedAll(ProtocolType.OPENAI, listOf("data: {oops"))
            throw AssertionError("应当抛出 ModelException")
        } catch (e: ModelException) {
            assertEquals(ModelErrorKind.BAD_RESPONSE, e.error.kind)
        }
    }

    @Test
    fun stream_error_event_is_raised() {
        try {
            feedAll(ProtocolType.ANTHROPIC, listOf("""data: {"type":"error","error":{"message":"overloaded"}}"""))
            throw AssertionError("应当抛出 ModelException")
        } catch (e: ModelException) {
            assertEquals(ModelErrorKind.API_ERROR, e.error.kind)
        }
    }
}
