package com.example.phoneagent.core.model

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

data class ParsedResponse(val text: String, val usage: Usage?, val finishReason: String?)

/**
 * 四种协议的非流式响应解析。usage 统一口径：outputTokens 是总输出（含 reasoning），
 * reasoningTokens 是其中的思考部分；服务端没返回的字段保持 null。
 */
object ResponseParsers {

    fun parse(protocol: ProtocolType, body: String, url: String = "", apiKey: String? = null): ParsedResponse {
        val root = parseJsonOrNull(body) as? JsonObject
            ?: throw ModelException(
                ModelError(
                    ModelErrorKind.BAD_RESPONSE,
                    "响应不是合法的 JSON 对象。\n请求地址：${Redactor.redactUrl(url, apiKey)}\n响应前 200 字：" +
                        Redactor.redact(body.trim().take(200), apiKey),
                    url,
                ),
            )
        return when (protocol) {
            ProtocolType.OPENAI -> openAi(root)
            ProtocolType.ANTHROPIC -> anthropic(root)
            ProtocolType.GEMINI -> gemini(root)
            ProtocolType.OLLAMA -> ollama(root)
        }
    }

    private fun apiError(message: String?): ModelException =
        ModelException(ModelError(ModelErrorKind.API_ERROR, "服务端返回了错误：${message ?: "（无详情）"}", detail = message))

    private fun contentToText(el: JsonElement?): String {
        el.asStr()?.let { return it }
        val arr = el.asArr() ?: return ""
        val sb = StringBuilder()
        for (part in arr) {
            val obj = part.asObj() ?: continue
            val type = obj["type"].asStr()
            if (type == null || type == "text") obj["text"].asStr()?.let { sb.append(it) }
        }
        return sb.toString()
    }

    private fun openAi(root: JsonObject): ParsedResponse {
        val choice = root["choices"].asArr()?.firstOrNull().asObj()
        if (choice == null) {
            val err = root["error"].asObj()
            if (err != null) throw apiError(err["message"].asStr())
        }
        val text = contentToText(choice?.get("message").asObj()?.get("content"))
        val u = root["usage"].asObj()
        val usage = u?.let {
            Usage(
                inputTokens = it["prompt_tokens"].asInt(),
                outputTokens = it["completion_tokens"].asInt(),
                reasoningTokens = it["completion_tokens_details"].asObj()?.get("reasoning_tokens").asInt(),
            )
        }
        return ParsedResponse(text, usage, choice?.get("finish_reason").asStr())
    }

    private fun anthropic(root: JsonObject): ParsedResponse {
        if (root["type"].asStr() == "error") throw apiError(root["error"].asObj()?.get("message").asStr())
        val sb = StringBuilder()
        for (block in root["content"].asArr() ?: emptyList<JsonElement>()) {
            val obj = block.asObj() ?: continue
            if (obj["type"].asStr() == "text") obj["text"].asStr()?.let { sb.append(it) }
        }
        val u = root["usage"].asObj()
        val usage = u?.let { Usage(it["input_tokens"].asInt(), it["output_tokens"].asInt(), null) }
        return ParsedResponse(sb.toString(), usage, root["stop_reason"].asStr())
    }

    internal fun geminiUsage(meta: JsonObject?): Usage? {
        if (meta == null) return null
        val prompt = meta["promptTokenCount"].asInt()
        val candidates = meta["candidatesTokenCount"].asInt()
        val thoughts = meta["thoughtsTokenCount"].asInt()
        // Gemini 的 candidatesTokenCount 不含思考 token，按输出计费时要加上
        val output = if (candidates == null && thoughts == null) null else (candidates ?: 0) + (thoughts ?: 0)
        return Usage(prompt, output, thoughts)
    }

    internal fun geminiText(candidate: JsonObject?): String {
        val sb = StringBuilder()
        for (part in candidate?.get("content").asObj()?.get("parts").asArr() ?: emptyList<JsonElement>()) {
            val obj = part.asObj() ?: continue
            if (obj["thought"].asBool() == true) continue
            obj["text"].asStr()?.let { sb.append(it) }
        }
        return sb.toString()
    }

    private fun gemini(root: JsonObject): ParsedResponse {
        root["error"].asObj()?.let { throw apiError(it["message"].asStr()) }
        val candidate = root["candidates"].asArr()?.firstOrNull().asObj()
        if (candidate == null) {
            val block = root["promptFeedback"].asObj()?.get("blockReason").asStr()
            if (block != null) {
                throw ModelException(
                    ModelError(ModelErrorKind.API_ERROR, "请求被服务端的安全策略拦截（$block）。", detail = block),
                )
            }
        }
        return ParsedResponse(
            geminiText(candidate),
            geminiUsage(root["usageMetadata"].asObj()),
            candidate?.get("finishReason").asStr(),
        )
    }

    private fun ollama(root: JsonObject): ParsedResponse {
        root["error"].asStr()?.let { throw apiError(it) }
        val text = root["message"].asObj()?.get("content").asStr().orEmpty()
        val input = root["prompt_eval_count"].asInt()
        val output = root["eval_count"].asInt()
        val usage = if (input == null && output == null) null else Usage(input, output, null)
        return ParsedResponse(text, usage, root["done_reason"].asStr())
    }
}

/** 模型列表响应的解析（SPEC 四·拉取模型列表）。 */
object ModelListParser {
    fun parse(protocol: ProtocolType, body: String): List<String> {
        val root = parseJsonOrNull(body) as? JsonObject ?: return emptyList()
        val ids = when (protocol) {
            ProtocolType.OPENAI, ProtocolType.ANTHROPIC ->
                (root["data"].asArr() ?: emptyList<JsonElement>()).mapNotNull { it.asObj()?.get("id").asStr() }
            ProtocolType.GEMINI ->
                (root["models"].asArr() ?: emptyList<JsonElement>())
                    .mapNotNull { it.asObj()?.get("name").asStr()?.removePrefix("models/") }
            ProtocolType.OLLAMA ->
                (root["models"].asArr() ?: emptyList<JsonElement>()).mapNotNull { it.asObj()?.get("name").asStr() }
        }
        return ids.distinct().sorted()
    }
}
