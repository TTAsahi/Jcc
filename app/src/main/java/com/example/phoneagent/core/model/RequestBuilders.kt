package com.example.phoneagent.core.model

import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** 四种协议的请求构造：只做字段差异转换，纯函数、可单测。 */
object RequestBuilders {

    fun build(
        cfg: ProviderConfig,
        apiKey: String?,
        params: RequestParams,
        req: ModelRequest,
        stream: Boolean,
    ): BuiltRequest {
        val body = when (cfg.protocol) {
            ProtocolType.OPENAI -> openAiBody(cfg, params, req, stream)
            ProtocolType.ANTHROPIC -> anthropicBody(cfg, params, req, stream)
            ProtocolType.GEMINI -> geminiBody(cfg, params, req)
            ProtocolType.OLLAMA -> ollamaBody(cfg, params, req, stream)
        }
        val merge = ExtraBodyMerger.merge(body, cfg.extraBodyJson, ExtraBodyMerger.reservedPaths(cfg.protocol))
        val mergeError = merge.error
        if (mergeError != null) throw ModelException(ModelError.badConfig(mergeError))
        val headerParse = ExtraBodyMerger.parseHeaders(cfg.extraHeadersJson)
        val headerError = headerParse.error
        if (headerError != null) throw ModelException(ModelError.badConfig(headerError))

        val headers = LinkedHashMap<String, String>()
        headers.putAll(authHeaders(cfg, apiKey))
        if (stream && cfg.protocol != ProtocolType.OLLAMA) headers["Accept"] = "text/event-stream"
        headers.putAll(headerParse.headers)

        val url = if (stream) UrlResolver.streamUrl(cfg) else UrlResolver.chatUrl(cfg)
        return BuiltRequest(url, headers, merge.body.toString(), merge.ignoredPaths)
    }

    /** GET 请求（拉取模型列表）。 */
    fun buildGet(cfg: ProviderConfig, apiKey: String?, url: String): BuiltRequest {
        val headerParse = ExtraBodyMerger.parseHeaders(cfg.extraHeadersJson)
        val headerError = headerParse.error
        if (headerError != null) throw ModelException(ModelError.badConfig(headerError))
        val headers = LinkedHashMap<String, String>()
        headers.putAll(authHeaders(cfg, apiKey))
        headers.putAll(headerParse.headers)
        return BuiltRequest(url, headers, null)
    }

    fun authHeaders(cfg: ProviderConfig, apiKey: String?): Map<String, String> {
        val key = apiKey?.trim().orEmpty()
        val h = LinkedHashMap<String, String>()
        when (cfg.protocol) {
            ProtocolType.OPENAI, ProtocolType.OLLAMA -> if (key.isNotEmpty()) h["Authorization"] = "Bearer $key"
            ProtocolType.ANTHROPIC -> {
                if (key.isNotEmpty()) h["x-api-key"] = key
                h["anthropic-version"] = "2023-06-01"
            }
            ProtocolType.GEMINI -> if (key.isNotEmpty()) h["x-goog-api-key"] = key
        }
        return h
    }

    private fun systemOrNull(req: ModelRequest): String? = req.system?.takeIf { it.isNotBlank() }

    private fun openAiBody(cfg: ProviderConfig, p: RequestParams, req: ModelRequest, stream: Boolean): JsonObject =
        buildJsonObject {
            put("model", cfg.modelId)
            putJsonArray("messages") {
                systemOrNull(req)?.let { sys ->
                    addJsonObject {
                        put("role", "system")
                        put("content", sys)
                    }
                }
                for (turn in req.turns) {
                    addJsonObject {
                        put("role", if (turn.role == TurnRole.USER) "user" else "assistant")
                        if (turn.images.isEmpty()) {
                            put("content", turn.text)
                        } else {
                            putJsonArray("content") {
                                for (img in turn.images) {
                                    img.label?.let { label ->
                                        addJsonObject {
                                            put("type", "text")
                                            put("text", label)
                                        }
                                    }
                                    addJsonObject {
                                        put("type", "image_url")
                                        putJsonObject("image_url") {
                                            put("url", "data:image/jpeg;base64," + img.base64Jpeg)
                                        }
                                    }
                                }
                                if (turn.text.isNotEmpty()) {
                                    addJsonObject {
                                        put("type", "text")
                                        put("text", turn.text)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            put(cfg.maxTokensField.jsonKey, p.maxTokens)
            p.temperature?.let { put("temperature", it) }
            if (stream) {
                put("stream", true)
                putJsonObject("stream_options") { put("include_usage", true) }
            }
            if (req.requireJson && cfg.supportsJsonMode) {
                putJsonObject("response_format") { put("type", "json_object") }
            }
        }

    private fun anthropicBody(cfg: ProviderConfig, p: RequestParams, req: ModelRequest, stream: Boolean): JsonObject =
        buildJsonObject {
            put("model", cfg.modelId)
            put("max_tokens", p.maxTokens)
            systemOrNull(req)?.let { put("system", it) }
            p.temperature?.let { put("temperature", it) }
            if (stream) put("stream", true)
            putJsonArray("messages") {
                for (turn in req.turns) {
                    addJsonObject {
                        put("role", if (turn.role == TurnRole.USER) "user" else "assistant")
                        putJsonArray("content") {
                            for (img in turn.images) {
                                img.label?.let { label ->
                                    addJsonObject {
                                        put("type", "text")
                                        put("text", label)
                                    }
                                }
                                addJsonObject {
                                    put("type", "image")
                                    putJsonObject("source") {
                                        put("type", "base64")
                                        put("media_type", "image/jpeg")
                                        put("data", img.base64Jpeg)
                                    }
                                }
                            }
                            // Anthropic 不接受空文本块
                            if (turn.text.isNotEmpty()) {
                                addJsonObject {
                                    put("type", "text")
                                    put("text", turn.text)
                                }
                            }
                        }
                    }
                }
            }
        }

    private fun geminiBody(cfg: ProviderConfig, p: RequestParams, req: ModelRequest): JsonObject =
        buildJsonObject {
            systemOrNull(req)?.let { sys ->
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") { addJsonObject { put("text", sys) } }
                }
            }
            putJsonArray("contents") {
                for (turn in req.turns) {
                    addJsonObject {
                        put("role", if (turn.role == TurnRole.USER) "user" else "model")
                        putJsonArray("parts") {
                            for (img in turn.images) {
                                img.label?.let { label -> addJsonObject { put("text", label) } }
                                addJsonObject {
                                    putJsonObject("inline_data") {
                                        put("mime_type", "image/jpeg")
                                        put("data", img.base64Jpeg)
                                    }
                                }
                            }
                            if (turn.text.isNotEmpty()) addJsonObject { put("text", turn.text) }
                        }
                    }
                }
            }
            putJsonObject("generationConfig") {
                put("maxOutputTokens", p.maxTokens)
                p.temperature?.let { put("temperature", it) }
                if (req.requireJson && cfg.supportsJsonMode) put("responseMimeType", "application/json")
            }
        }

    private fun ollamaBody(cfg: ProviderConfig, p: RequestParams, req: ModelRequest, stream: Boolean): JsonObject =
        buildJsonObject {
            put("model", cfg.modelId)
            put("stream", stream)
            putJsonArray("messages") {
                systemOrNull(req)?.let { sys ->
                    addJsonObject {
                        put("role", "system")
                        put("content", sys)
                    }
                }
                for (turn in req.turns) {
                    addJsonObject {
                        put("role", if (turn.role == TurnRole.USER) "user" else "assistant")
                        put("content", turn.text)
                        if (turn.images.isNotEmpty()) {
                            putJsonArray("images") { addImages(turn.images) }
                        }
                    }
                }
            }
            putJsonObject("options") {
                put("num_predict", p.maxTokens)
                p.temperature?.let { put("temperature", it) }
            }
            if (req.requireJson && cfg.supportsJsonMode) put("format", "json")
        }

    private fun JsonArrayBuilder.addImages(images: List<ImagePayload>) {
        for (img in images) add(img.base64Jpeg)
    }
}
