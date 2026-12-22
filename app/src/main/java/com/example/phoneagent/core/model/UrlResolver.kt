package com.example.phoneagent.core.model

import java.net.URLEncoder

/**
 * URL 解析的唯一实现（SPEC 四）：UI 的「实际请求地址」预览与网络层共用，不得另写一份。
 * 规则：去首尾空白与末尾 /；chatPath 为完整 URL 时直接使用；否则 baseUrl + path，
 * 并对 baseUrl 末尾与 path 开头重叠的路径段只保留一份（不得出现 /v1/v1）。
 */
object UrlResolver {
    private val ORIGIN = Regex("^(https?://[^/]+)(.*)$", RegexOption.IGNORE_CASE)

    fun defaultBase(p: ProtocolType): String = when (p) {
        ProtocolType.ANTHROPIC -> "https://api.anthropic.com"
        ProtocolType.GEMINI -> "https://generativelanguage.googleapis.com"
        ProtocolType.OPENAI, ProtocolType.OLLAMA -> ""
    }

    fun defaultChatPath(p: ProtocolType): String = when (p) {
        ProtocolType.OPENAI -> "/chat/completions"
        ProtocolType.ANTHROPIC -> "/v1/messages"
        ProtocolType.GEMINI -> "/v1beta/models/{modelId}:generateContent"
        ProtocolType.OLLAMA -> "/api/chat"
    }

    fun defaultModelsPath(p: ProtocolType): String = when (p) {
        ProtocolType.OPENAI -> "/models"
        ProtocolType.ANTHROPIC -> "/v1/models"
        ProtocolType.GEMINI -> "/v1beta/models"
        ProtocolType.OLLAMA -> "/api/tags"
    }

    fun normalizeBase(raw: String): String = raw.trim().trimEnd('/')

    private fun isFullUrl(path: String): Boolean =
        path.startsWith("http://", ignoreCase = true) || path.startsWith("https://", ignoreCase = true)

    /** 带「段重叠去重」的拼接；path 里的查询串原样保留在末尾。 */
    fun join(baseRaw: String, pathRaw: String): String {
        val path = pathRaw.trim()
        if (isFullUrl(path)) return path
        val base = normalizeBase(baseRaw)

        val queryStart = path.indexOf('?')
        val pathOnly = if (queryStart >= 0) path.substring(0, queryStart) else path
        val query = if (queryStart >= 0) path.substring(queryStart) else ""

        val match = ORIGIN.matchEntire(base)
        val baseSegments = match?.groupValues?.get(2)?.split('/')?.filter { it.isNotEmpty() } ?: emptyList()
        val pathSegments = pathOnly.split('/').filter { it.isNotEmpty() }

        var overlap = 0
        for (k in minOf(baseSegments.size, pathSegments.size) downTo 1) {
            if (baseSegments.takeLast(k) == pathSegments.take(k)) {
                overlap = k
                break
            }
        }
        val sb = StringBuilder(base)
        for (seg in pathSegments.drop(overlap)) sb.append('/').append(seg)
        sb.append(query)
        return sb.toString()
    }

    private fun substituteModel(path: String, modelId: String): String {
        if (!path.contains("{modelId}")) return path
        val id = modelId.trim().removePrefix("models/")
        val encoded = URLEncoder.encode(id, "UTF-8").replace("+", "%20")
        return path.replace("{modelId}", encoded)
    }

    private fun effectiveBase(c: ProviderConfig): String = c.baseUrl.ifBlank { defaultBase(c.protocol) }

    fun chatUrl(c: ProviderConfig): String {
        val path = c.chatPath.ifBlank { defaultChatPath(c.protocol) }
        return join(effectiveBase(c), substituteModel(path, c.modelId))
    }

    /** 流式地址：除 Gemini 外与非流式相同；Gemini 换成 streamGenerateContent 并要求 SSE。 */
    fun streamUrl(c: ProviderConfig): String {
        val url = chatUrl(c)
        if (c.protocol != ProtocolType.GEMINI) return url
        val streaming = url.replace(":generateContent", ":streamGenerateContent")
        return if (streaming.contains("alt=sse")) {
            streaming
        } else if (streaming.contains('?')) {
            "$streaming&alt=sse"
        } else {
            "$streaming?alt=sse"
        }
    }

    fun modelsUrl(c: ProviderConfig): String = join(effectiveBase(c), defaultModelsPath(c.protocol))

    /** baseUrl 的基本校验；返回要展示的中文错误，合法返回 null。chatPath 是完整 URL 时不要求 baseUrl。 */
    fun validate(c: ProviderConfig): String? {
        if (isFullUrl(c.chatPath.trim())) return null
        val base = effectiveBase(c).trim()
        if (base.isEmpty()) return "请填写 baseUrl。"
        if (!base.startsWith("http://", true) && !base.startsWith("https://", true)) {
            return "baseUrl 必须以 http:// 或 https:// 开头。"
        }
        if (c.modelId.isBlank()) return "请填写模型 ID。"
        return null
    }

    /** 404 / 405 时的备选 baseUrl：以 /v1 结尾就去掉，否则补一个 /v1（SPEC 四·测试连通性）。 */
    fun probeBaseCandidates(baseRaw: String): List<String> {
        val base = normalizeBase(baseRaw)
        if (base.isEmpty()) return emptyList()
        return if (base.endsWith("/v1")) listOf(base.removeSuffix("/v1")) else listOf("$base/v1")
    }
}
