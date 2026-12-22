package com.example.phoneagent.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeTransport(responses: List<HttpResult>, private val lines: List<String> = emptyList()) : Transport {
    private val queue = ArrayDeque(responses)
    val requests = mutableListOf<BuiltRequest>()

    override suspend fun execute(req: BuiltRequest, timeoutSec: Int): HttpResult {
        requests.add(req)
        return queue.removeFirst()
    }

    override fun streamLines(req: BuiltRequest, timeoutSec: Int): Flow<String> {
        requests.add(req)
        return flowOf(*lines.toTypedArray())
    }
}

private class CollectingSink : UsageSink {
    val records = mutableListOf<UsageRecord>()
    override suspend fun record(record: UsageRecord) {
        records.add(record)
    }
}

class ModelClientTest {

    private val provider = ProviderConfig(
        id = 7, name = "测试", protocol = ProtocolType.OPENAI, baseUrl = "https://a.com/v1",
        modelId = "m1", inputPricePerM = 2.0, outputPricePerM = 8.0,
    )

    private fun openAiReply(content: String, promptTokens: Int = 100, completionTokens: Int = 20): HttpResult =
        HttpResult(
            200,
            buildJsonObject {
                putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content", content) } } }
                putJsonObject("usage") {
                    put("prompt_tokens", promptTokens)
                    put("completion_tokens", completionTokens)
                }
            }.toString(),
        )

    private fun client(
        transport: Transport,
        sink: UsageSink,
        cfg: ProviderConfig = provider,
        allowCleartext: Boolean = false,
    ) = ModelClient(
        provider = cfg, apiKey = "sk-test-key", params = RoleParams.resolve(cfg, null), role = Role.BASELINE,
        transport = transport, allowCleartext = allowCleartext, usageSink = sink,
    )

    private fun decisionRequest() = DecisionRequest(
        imageJpeg = byteArrayOf(1, 2, 3), sentWidth = 1024, sentHeight = 461,
        originalWidth = 2400, originalHeight = 1080,
        systemPrompt = "SYS", userPrompt = "做决定", history = emptyList(),
        screenWidth = 2400, screenHeight = 1080, coordinateMode = CoordinateMode.NORM_1000,
    )

    private val goodDecision =
        """{"thought":"买牌","actions":[{"action":"tap","x":500,"y":500}],"confidence":0.9}"""

    @Test
    fun decide_success_maps_coordinates_and_records_usage_and_cost() = runTest {
        val sink = CollectingSink()
        val transport = FakeTransport(listOf(openAiReply(goodDecision)))
        val r = client(transport, sink).decide(decisionRequest())

        assertNull(r.error)
        assertEquals(listOf<ModelAction>(ModelAction.Tap(500, 500)), r.actions)
        assertEquals(listOf<ModelAction>(ModelAction.Tap(1200, 540)), r.actionsOriginal)
        assertEquals(Usage(100, 20, null), r.usage)
        assertEquals(1, transport.requests.size)
        assertTrue(transport.requests[0].body!!.contains("data:image/jpeg;base64,AQID"))
        assertEquals("Bearer sk-test-key", transport.requests[0].headers["Authorization"])

        assertEquals(1, sink.records.size)
        val rec = sink.records[0]
        assertEquals("decide", rec.kind)
        assertEquals("BASELINE", rec.roleKey)
        assertTrue(rec.success)
        assertEquals(100, rec.inputTokens)
        assertEquals(20, rec.outputTokens)
        assertEquals((100 * 2.0 + 20 * 8.0) / 1_000_000.0, rec.cost!!, 1e-12)
    }

    @Test
    fun decide_retries_once_on_unparseable_output() = runTest {
        val sink = CollectingSink()
        val transport = FakeTransport(listOf(openAiReply("我觉得不用操作"), openAiReply(goodDecision)))
        val r = client(transport, sink).decide(decisionRequest())
        assertNull(r.error)
        assertEquals(2, transport.requests.size)
        assertEquals(2, sink.records.size)
        assertEquals(1, r.actions.size)
    }

    @Test
    fun decide_gives_up_after_one_retry_and_skips_the_step() = runTest {
        val transport = FakeTransport(listOf(openAiReply("乱说"), openAiReply("还是乱说")))
        val r = client(transport, CollectingSink()).decide(decisionRequest())
        assertEquals(ModelErrorKind.PARSE_ERROR, r.error!!.kind)
        assertEquals("parse_error", r.error!!.typeTag)
        assertTrue(r.actions.isEmpty())
        assertEquals("还是乱说", r.rawText)
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun an_invalid_action_makes_the_whole_step_a_parse_error() = runTest {
        val bad = """{"actions":[{"action":"tap","x":1,"y":1},{"action":"tap","x":9999,"y":1}]}"""
        val transport = FakeTransport(listOf(openAiReply(bad), openAiReply(bad)))
        val r = client(transport, CollectingSink()).decide(decisionRequest())
        assertEquals(ModelErrorKind.PARSE_ERROR, r.error!!.kind)
        assertTrue(r.actions.isEmpty())
    }

    @Test
    fun http_429_is_retried_with_backoff_then_succeeds() = runTest {
        val transport = FakeTransport(listOf(HttpResult(429, "{}"), HttpResult(503, "{}"), openAiReply(goodDecision)))
        val sink = CollectingSink()
        val r = client(transport, sink).decide(decisionRequest())
        assertNull(r.error)
        assertEquals(3, transport.requests.size)
        assertEquals(1, sink.records.size)
    }

    @Test
    fun http_429_gives_up_after_two_retries() = runTest {
        val transport = FakeTransport(listOf(HttpResult(429, "{}"), HttpResult(429, "{}"), HttpResult(429, "{}")))
        val sink = CollectingSink()
        val r = client(transport, sink).decide(decisionRequest())
        assertEquals(ModelErrorKind.RATE_LIMITED, r.error!!.kind)
        assertEquals(3, transport.requests.size)
        assertFalse(sink.records.single().success)
        assertEquals("http_429", sink.records.single().errorTag)
        assertNull(sink.records.single().inputTokens)
    }

    @Test
    fun http_404_is_not_retried_and_carries_the_redacted_url() = runTest {
        val transport = FakeTransport(listOf(HttpResult(404, """{"error":"nope"}""")))
        val r = client(transport, CollectingSink()).decide(decisionRequest())
        assertEquals(ModelErrorKind.NOT_FOUND, r.error!!.kind)
        assertEquals(404, r.error!!.httpStatus)
        assertTrue(r.error!!.message.contains("https://a.com/v1/chat/completions"))
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun html_with_200_is_reported_as_not_an_endpoint() = runTest {
        val transport = FakeTransport(listOf(HttpResult(200, "<html><body>login</body></html>")))
        val r = client(transport, CollectingSink()).decide(decisionRequest())
        assertEquals(ModelErrorKind.HTML_RESPONSE, r.error!!.kind)
    }

    @Test
    fun cleartext_to_a_public_host_is_blocked_before_any_request() = runTest {
        val transport = FakeTransport(emptyList())
        val cfg = provider.copy(baseUrl = "http://example.com/v1")
        val r = client(transport, CollectingSink(), cfg).decide(decisionRequest())
        assertEquals(ModelErrorKind.CLEARTEXT_BLOCKED, r.error!!.kind)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun cleartext_is_allowed_when_the_setting_is_on() = runTest {
        val transport = FakeTransport(listOf(openAiReply(goodDecision)))
        val cfg = provider.copy(baseUrl = "http://example.com/v1")
        val r = client(transport, CollectingSink(), cfg, allowCleartext = true).decide(decisionRequest())
        assertNull(r.error)
    }

    @Test
    fun a_provider_without_vision_cannot_decide() = runTest {
        val transport = FakeTransport(emptyList())
        val r = client(transport, CollectingSink(), provider.copy(supportsVision = false)).decide(decisionRequest())
        assertEquals(ModelErrorKind.BAD_CONFIG, r.error!!.kind)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun a_disabled_provider_is_rejected() = runTest {
        val transport = FakeTransport(emptyList())
        val r = client(transport, CollectingSink(), provider.copy(enabled = false)).decide(decisionRequest())
        assertEquals(ModelErrorKind.BAD_CONFIG, r.error!!.kind)
    }

    @Test
    fun complete_returns_text_and_usage_without_images() = runTest {
        val transport = FakeTransport(listOf(openAiReply("答案", 10, 3)))
        val req = ModelRequest("S", listOf(ChatTurn(TurnRole.USER, "问题")))
        val r = client(transport, CollectingSink()).complete(req)
        assertNull(r.error)
        assertEquals("答案", r.text)
        assertEquals(Usage(10, 3, null), r.usage)
    }

    @Test
    fun complete_reports_errors_instead_of_throwing() = runTest {
        val transport = FakeTransport(listOf(HttpResult(401, "{}")))
        val r = client(transport, CollectingSink()).complete(ModelRequest(null, listOf(ChatTurn(TurnRole.USER, "x"))))
        assertEquals(ModelErrorKind.UNAUTHORIZED, r.error!!.kind)
        assertEquals("", r.text)
    }

    @Test
    fun missing_usage_is_recorded_as_null_not_zero() = runTest {
        val noUsage = HttpResult(
            200,
            buildJsonObject {
                putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content", goodDecision) } } }
            }.toString(),
        )
        val sink = CollectingSink()
        client(FakeTransport(listOf(noUsage)), sink).decide(decisionRequest())
        val rec = sink.records.single()
        assertNull(rec.inputTokens)
        assertNull(rec.outputTokens)
        assertNull(rec.cost)
    }

    @Test
    fun stream_emits_events_and_records_usage() = runTest {
        val lines = listOf(
            """data: {"choices":[{"delta":{"content":"你"}}]}""",
            """data: {"choices":[{"delta":{"content":"好"}}]}""",
            """data: {"choices":[],"usage":{"prompt_tokens":4,"completion_tokens":2}}""",
            "data: [DONE]",
        )
        val transport = FakeTransport(emptyList(), lines)
        val sink = CollectingSink()
        val events = client(transport, sink).stream(ModelRequest(null, listOf(ChatTurn(TurnRole.USER, "hi")))).toList()
        assertEquals(StreamEvent.Text("你"), events[0])
        assertEquals(StreamEvent.UsageUpdate(Usage(4, 2, null)), events.last())
        assertEquals("stream", sink.records.single().kind)
        assertEquals(4, sink.records.single().inputTokens)
        assertTrue(transport.requests.single().body!!.contains("\"stream\":true"))
    }

    @Test
    fun test_connection_succeeds_directly() = runTest {
        val transport = FakeTransport(listOf(openAiReply("pong")))
        val report = client(transport, CollectingSink()).testConnection()
        assertTrue(report.ok)
        assertNull(report.workingBaseUrl)
        assertTrue(transport.requests.single().body!!.contains("\"max_tokens\":16"))
    }

    @Test
    fun test_connection_probes_an_alternative_base_after_404() = runTest {
        val cfg = provider.copy(baseUrl = "https://a.com")
        val transport = FakeTransport(listOf(HttpResult(404, "{}"), openAiReply("pong")))
        val report = client(transport, CollectingSink(), cfg).testConnection()
        assertTrue(report.ok)
        assertEquals("https://a.com/v1", report.workingBaseUrl)
        assertEquals(2, report.triedUrls.size)
        assertEquals("https://a.com/v1/chat/completions", transport.requests[1].url)
    }

    @Test
    fun test_connection_lists_every_tried_address_on_failure() = runTest {
        val cfg = provider.copy(baseUrl = "https://a.com")
        val transport = FakeTransport(listOf(HttpResult(404, "{}"), HttpResult(404, "{}")))
        val report = client(transport, CollectingSink(), cfg).testConnection()
        assertFalse(report.ok)
        assertEquals(ModelErrorKind.NOT_FOUND, report.error!!.kind)
        assertTrue(report.message.contains("https://a.com/chat/completions"))
        assertTrue(report.message.contains("https://a.com/v1/chat/completions"))
    }

    @Test
    fun non_openai_protocols_are_not_probed() = runTest {
        val cfg = ProviderConfig(
            name = "a", protocol = ProtocolType.ANTHROPIC, baseUrl = "https://proxy.example.com", modelId = "c",
        )
        val transport = FakeTransport(listOf(HttpResult(404, "{}")))
        val report = client(transport, CollectingSink(), cfg).testConnection()
        assertFalse(report.ok)
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun fetch_models_uses_get_and_parses_ids() = runTest {
        val body = buildJsonObject {
            putJsonArray("data") { addJsonObject { put("id", "m2") }; addJsonObject { put("id", "m1") } }
        }.toString()
        val transport = FakeTransport(listOf(HttpResult(200, body)))
        val r = client(transport, CollectingSink()).fetchModels()
        assertNull(r.error)
        assertEquals(listOf("m1", "m2"), r.models)
        assertNull(transport.requests.single().body)
        assertEquals("https://a.com/v1/models", transport.requests.single().url)
    }

    @Test
    fun fetch_models_failure_is_reported_not_thrown() = runTest {
        val transport = FakeTransport(listOf(HttpResult(401, "{}")))
        val r = client(transport, CollectingSink()).fetchModels()
        assertNotNull(r.error)
        assertTrue(r.models.isEmpty())
    }

    @Test
    fun role_binding_overrides_provider_defaults() {
        val binding = RoleBinding(roleKey = "PLANNER", providerId = 7, maxTokens = 4096, timeoutSec = 120, temperature = 0.1)
        val p = RoleParams.resolve(provider, binding)
        assertEquals(4096, p.maxTokens)
        assertEquals(120, p.timeoutSec)
        assertEquals(0.1, p.temperature!!, 1e-9)
        val d = RoleParams.resolve(provider, RoleBinding(roleKey = "PLANNER"))
        assertEquals(800, d.maxTokens)
        assertEquals(60, d.timeoutSec)
        assertNull(d.temperature)
        assertEquals(Role.PLANNER, binding.role)
    }
}
