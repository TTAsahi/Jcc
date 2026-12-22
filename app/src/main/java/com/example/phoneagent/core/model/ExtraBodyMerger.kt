package com.example.phoneagent.core.model

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

data class MergeOutcome(
    val body: JsonObject,
    /** 命中保留字段而被忽略的键路径，例如 "model"、"generationConfig.temperature"。 */
    val ignoredPaths: List<String>,
    val error: String?,
)

data class HeaderParse(val headers: Map<String, String>, val error: String?)

/**
 * extraBodyJson 与请求体的深合并（SPEC 四）：对象递归合并，其余类型整体替换；
 * 禁止覆盖由 App 管理的保留字段，非法覆盖时忽略该键并回报给 UI。
 */
object ExtraBodyMerger {

    fun reservedPaths(protocol: ProtocolType): Set<String> = when (protocol) {
        ProtocolType.OPENAI -> setOf(
            "model", "messages", "stream", "temperature",
            "max_tokens", "max_completion_tokens", "stream_options", "tools", "tool_choice",
        )
        ProtocolType.ANTHROPIC -> setOf(
            "model", "messages", "system", "stream", "temperature", "max_tokens", "tools",
        )
        ProtocolType.GEMINI -> setOf(
            "contents", "systemInstruction", "tools",
            "generationConfig.temperature", "generationConfig.maxOutputTokens",
        )
        ProtocolType.OLLAMA -> setOf(
            "model", "messages", "stream", "tools", "options.temperature", "options.num_predict",
        )
    }

    fun merge(base: JsonObject, extraText: String, reserved: Set<String>): MergeOutcome {
        if (extraText.isBlank()) return MergeOutcome(base, emptyList(), null)
        val parsed = parseJsonOrNull(extraText)
        val extra = parsed as? JsonObject
            ?: return MergeOutcome(base, emptyList(), "extraBodyJson 不是合法的 JSON 对象。")
        val ignored = mutableListOf<String>()
        val merged = mergeInto(base, extra, "", reserved, ignored)
        return MergeOutcome(merged, ignored, null)
    }

    private fun mergeInto(
        base: JsonObject,
        extra: JsonObject,
        prefix: String,
        reserved: Set<String>,
        ignored: MutableList<String>,
    ): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(base)
        for ((key, value) in extra) {
            val path = if (prefix.isEmpty()) key else "$prefix.$key"
            if (path in reserved) {
                ignored.add(path)
                continue
            }
            val existing = out[key]
            if (existing is JsonObject && value is JsonObject) {
                out[key] = mergeInto(existing, value, path, reserved, ignored)
            } else {
                out[key] = value
            }
        }
        return JsonObject(out)
    }

    /** extraHeaders(JSON)：形如 {"X-Foo":"bar"}；数值等会转成字符串。 */
    fun parseHeaders(text: String): HeaderParse {
        if (text.isBlank()) return HeaderParse(emptyMap(), null)
        val obj = parseJsonOrNull(text) as? JsonObject
            ?: return HeaderParse(emptyMap(), "extraHeaders 不是合法的 JSON 对象。")
        val map = LinkedHashMap<String, String>()
        for ((k, v) in obj) {
            val s = v.asStr() ?: return HeaderParse(emptyMap(), "extraHeaders 的值必须是字符串或数字：$k")
            map[k] = s
        }
        return HeaderParse(map, null)
    }
}
