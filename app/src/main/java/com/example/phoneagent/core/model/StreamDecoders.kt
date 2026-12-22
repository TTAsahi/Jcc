package com.example.phoneagent.core.model

import kotlinx.serialization.json.JsonObject

/** 逐行解码流式响应（SSE 或 NDJSON）。一行可能产生 0~多个事件。 */
interface StreamDecoder {
    fun feed(line: String): List<StreamEvent>
}

object StreamDecoders {

    fun create(protocol: ProtocolType): StreamDecoder = when (protocol) {
        ProtocolType.OPENAI -> OpenAiDecoder()
        ProtocolType.ANTHROPIC -> AnthropicDecoder()
        ProtocolType.GEMINI -> GeminiDecoder()
        ProtocolType.OLLAMA -> OllamaDecoder()
    }

    private fun badChunk(payload: String): ModelException =
        ModelException(
            ModelError(ModelErrorKind.BAD_RESPONSE, "流式响应里有无法解析的数据：${payload.take(120)}", detail = payload.take(200)),
        )

    /** SSE：只处理 data: 行；event: / 注释 / 空行忽略。非 data 行返回 null。 */
    private fun ssePayload(line: String): String? {
        val t = line.trim()
        if (!t.startsWith("data:")) return null
        return t.removePrefix("data:").trim()
    }

    private fun parseChunk(payload: String): JsonObject =
        parseJsonOrNull(payload) as? JsonObject ?: throw badChunk(payload)

    private fun apiError(message: String?): ModelException =
        ModelException(ModelError(ModelErrorKind.API_ERROR, "服务端返回了错误：${message ?: "（无详情）"}", detail = message))

    private class OpenAiDecoder : StreamDecoder {
        override fun feed(line: String): List<StreamEvent> {
            val payload = ssePayload(line) ?: return emptyList()
            if (payload.isEmpty() || payload == "[DONE]") return emptyList()
            val root = parseChunk(payload)
            root["error"].asObj()?.let { throw apiError(it["message"].asStr()) }
            val events = mutableListOf<StreamEvent>()
            val delta = root["choices"].asArr()?.firstOrNull().asObj()?.get("delta").asObj()
            val text = delta?.get("content").asStr()
            if (!text.isNullOrEmpty()) events.add(StreamEvent.Text(text))
            root["usage"].asObj()?.let {
                events.add(
                    StreamEvent.UsageUpdate(
                        Usage(
                            it["prompt_tokens"].asInt(),
                            it["completion_tokens"].asInt(),
                            it["completion_tokens_details"].asObj()?.get("reasoning_tokens").asInt(),
                        ),
                    ),
                )
            }
            return events
        }
    }

    private class AnthropicDecoder : StreamDecoder {
        private var input: Int? = null
        private var output: Int? = null

        override fun feed(line: String): List<StreamEvent> {
            val payload = ssePayload(line) ?: return emptyList()
            if (payload.isEmpty()) return emptyList()
            val root = parseChunk(payload)
            return when (root["type"].asStr()) {
                "message_start" -> {
                    val usage = root["message"].asObj()?.get("usage").asObj()
                    input = usage?.get("input_tokens").asInt()
                    output = usage?.get("output_tokens").asInt()
                    listOf(StreamEvent.UsageUpdate(Usage(input, output, null)))
                }
                "content_block_delta" -> {
                    val delta = root["delta"].asObj()
                    val text = if (delta?.get("type").asStr() == "text_delta") delta?.get("text").asStr() else null
                    if (text.isNullOrEmpty()) emptyList() else listOf(StreamEvent.Text(text))
                }
                "message_delta" -> {
                    output = root["usage"].asObj()?.get("output_tokens").asInt() ?: output
                    listOf(StreamEvent.UsageUpdate(Usage(input, output, null)))
                }
                "error" -> throw apiError(root["error"].asObj()?.get("message").asStr())
                else -> emptyList()
            }
        }
    }

    private class GeminiDecoder : StreamDecoder {
        override fun feed(line: String): List<StreamEvent> {
            val payload = ssePayload(line) ?: return emptyList()
            if (payload.isEmpty()) return emptyList()
            val root = parseChunk(payload)
            root["error"].asObj()?.let { throw apiError(it["message"].asStr()) }
            val events = mutableListOf<StreamEvent>()
            val candidate = root["candidates"].asArr()?.firstOrNull().asObj()
            val text = ResponseParsers.geminiText(candidate)
            if (text.isNotEmpty()) events.add(StreamEvent.Text(text))
            ResponseParsers.geminiUsage(root["usageMetadata"].asObj())?.let { events.add(StreamEvent.UsageUpdate(it)) }
            return events
        }
    }

    /** Ollama：每行一个 JSON 对象（NDJSON），不带 data: 前缀。 */
    private class OllamaDecoder : StreamDecoder {
        override fun feed(line: String): List<StreamEvent> {
            val t = line.trim()
            if (t.isEmpty()) return emptyList()
            val root = parseChunk(t)
            root["error"].asStr()?.let { throw apiError(it) }
            val events = mutableListOf<StreamEvent>()
            val text = root["message"].asObj()?.get("content").asStr()
            if (!text.isNullOrEmpty()) events.add(StreamEvent.Text(text))
            if (root["done"].asBool() == true) {
                val input = root["prompt_eval_count"].asInt()
                val output = root["eval_count"].asInt()
                if (input != null || output != null) events.add(StreamEvent.UsageUpdate(Usage(input, output, null)))
            }
            return events
        }
    }
}
