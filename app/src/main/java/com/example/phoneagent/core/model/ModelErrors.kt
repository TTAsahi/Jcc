package com.example.phoneagent.core.model

import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

enum class ModelErrorKind {
    NO_NETWORK_PERMISSION,
    UNKNOWN_HOST,
    TLS_ERROR,
    CLEARTEXT_BLOCKED,
    UNAUTHORIZED,
    NOT_FOUND,
    METHOD_NOT_ALLOWED,
    RATE_LIMITED,
    TIMEOUT,
    IMAGE_UNSUPPORTED,
    HTML_RESPONSE,
    HTTP_ERROR,
    PARSE_ERROR,
    BAD_RESPONSE,
    API_ERROR,
    BAD_CONFIG,
    NETWORK,
    DEADLINE_MISS,
    UNKNOWN,
}

/** message 是面向用户的中文原因，其中的地址与响应片段已经脱敏。 */
data class ModelError(
    val kind: ModelErrorKind,
    val message: String,
    val url: String? = null,
    val httpStatus: Int? = null,
    val detail: String? = null,
) {
    /** SPEC 四：parse_error / timeout / deadline_miss / http_xxx。 */
    val typeTag: String
        get() = when {
            kind == ModelErrorKind.PARSE_ERROR -> "parse_error"
            kind == ModelErrorKind.TIMEOUT -> "timeout"
            kind == ModelErrorKind.DEADLINE_MISS -> "deadline_miss"
            httpStatus != null -> "http_$httpStatus"
            else -> kind.name.lowercase()
        }

    companion object {
        fun badConfig(message: String) = ModelError(ModelErrorKind.BAD_CONFIG, message)
    }
}

class ModelException(val error: ModelError) : Exception(error.message)

/** 流式请求收到非 2xx 状态时由传输层抛出，交给翻译器处理。 */
class HttpStatusException(val status: Int, val body: String) : IOException("HTTP $status")

/** 密钥脱敏：任何会展示给用户或写进日志的文本都要先经过这里。 */
object Redactor {
    private val BEARER = Regex("(?i)bearer\\s+[A-Za-z0-9._\\-~+/=]+")
    private val KEY_VALUE = Regex(
        "(?i)((?:api[-_]?key|authorization|x-api-key|x-goog-api-key)\"?\\s*[:=]\\s*\"?)([^\\s\",}]+)",
    )
    private val URL_KEY = Regex("(?i)([?&](?:key|api_key|apikey|access_token)=)[^&\\s]+")

    fun redact(text: String, apiKey: String?): String {
        var s = text
        if (!apiKey.isNullOrBlank() && apiKey.length >= 4) s = s.replace(apiKey, "***")
        s = BEARER.replace(s) { "Bearer ***" }
        s = KEY_VALUE.replace(s) { m -> m.groupValues[1] + "***" }
        return s
    }

    fun redactUrl(url: String, apiKey: String?): String {
        val s = redact(url, apiKey)
        return URL_KEY.replace(s) { m -> m.groupValues[1] + "***" }
    }
}

/** 把网络异常与 HTTP 响应翻译成中文原因（SPEC 四·连通性与请求错误）。 */
object ErrorTranslator {

    fun looksLikeHtml(text: String): Boolean {
        val t = text.trimStart().take(300).lowercase()
        return t.startsWith("<!doctype html") || t.startsWith("<html") || t.contains("<html")
    }

    private fun imageRelated(body: String): Boolean {
        val t = body.lowercase()
        return listOf("image", "vision", "multimodal", "image_url", "图片", "图像").any { t.contains(it) }
    }

    fun fromHttp(status: Int, body: String, url: String, apiKey: String?): ModelError {
        val trimmed = body.trim()
        val snippet = Redactor.redact(trimmed.take(200), apiKey)
        val shownUrl = Redactor.redactUrl(url, apiKey)
        val (kind, reason) = when {
            looksLikeHtml(trimmed) ->
                ModelErrorKind.HTML_RESPONSE to "返回的是网页（HTML）而不是 JSON，该地址不是 API 端点。"
            status == 401 || status == 403 ->
                ModelErrorKind.UNAUTHORIZED to "密钥无效或没有权限（HTTP $status）。请检查 API Key 与账号权限。"
            status == 404 ->
                ModelErrorKind.NOT_FOUND to "请求路径有误（HTTP 404）。请核对 baseUrl 与 chatPath。"
            status == 405 ->
                ModelErrorKind.METHOD_NOT_ALLOWED to "该地址不接受此请求方法（HTTP 405），多半是路径不对。"
            status == 429 ->
                ModelErrorKind.RATE_LIMITED to "请求被限流（HTTP 429）。请稍后再试或降低并发。"
            status == 400 && imageRelated(trimmed) ->
                ModelErrorKind.IMAGE_UNSUPPORTED to "请求被拒绝（HTTP 400），可能是该模型不支持图片，建议关闭「支持图片输入」。"
            else ->
                ModelErrorKind.HTTP_ERROR to "服务端返回错误（HTTP $status）。"
        }
        return ModelError(kind, compose(reason, shownUrl, status, snippet), shownUrl, status, snippet)
    }

    /** 状态码为 2xx 但内容是 HTML。 */
    fun htmlResponse(url: String, apiKey: String?): ModelError {
        val shownUrl = Redactor.redactUrl(url, apiKey)
        return ModelError(
            ModelErrorKind.HTML_RESPONSE,
            compose("返回的是网页（HTML）而不是 JSON，该地址不是 API 端点。", shownUrl, null, ""),
            shownUrl,
        )
    }

    fun fromThrowable(e: Throwable, url: String, apiKey: String?): ModelError {
        val shownUrl = Redactor.redactUrl(url, apiKey)
        val msg = Redactor.redact(e.message ?: "", apiKey)
        val lower = msg.lowercase()
        val (kind, reason) = when {
            msg.contains("EPERM") ->
                ModelErrorKind.NO_NETWORK_PERMISSION to
                    "应用没有联网权限——请检查 AndroidManifest 是否声明 INTERNET，或系统的「联网控制 / 网络权限」是否被关闭。"
            lower.contains("cleartext") ->
                ModelErrorKind.CLEARTEXT_BLOCKED to "系统不允许明文 http 访问。请改用 https，或在设置里打开「允许 http」。"
            e is UnknownHostException ->
                ModelErrorKind.UNKNOWN_HOST to "域名解析失败，请检查 baseUrl 是否写对、手机是否联网。"
            e is SSLException ->
                ModelErrorKind.TLS_ERROR to "SSL / 证书错误，无法建立安全连接。"
            e is InterruptedIOException ->
                ModelErrorKind.TIMEOUT to "请求超时。可以调大该 Provider 的超时秒数，或换更快的模型。"
            e is IOException ->
                ModelErrorKind.NETWORK to "网络错误：${msg.take(120)}"
            else ->
                ModelErrorKind.UNKNOWN to "未知错误（${e.javaClass.simpleName}）。"
        }
        return ModelError(kind, compose(reason, shownUrl, null, ""), shownUrl, null, msg.take(200))
    }

    private fun compose(reason: String, shownUrl: String, status: Int?, snippet: String): String =
        buildString {
            append(reason)
            append("\n请求地址：").append(shownUrl)
            if (status != null) append("\nHTTP 状态：").append(status)
            if (snippet.isNotEmpty()) append("\n响应前 200 字：").append(snippet)
        }
}

/** http（明文）放行策略（SPEC 一）：https 总是允许；http 仅限 Ollama、内网地址，或用户在设置里打开了开关。 */
object CleartextPolicy {
    private val HOST = Regex("^http://([^/:?#]+|\\[[^\\]]+\\])", RegexOption.IGNORE_CASE)
    private val IPV4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

    fun isPrivateHost(rawHost: String): Boolean {
        val host = rawHost.lowercase().removePrefix("[").removeSuffix("]")
        if (host == "localhost" || host.endsWith(".local") || host == "::1") return true
        val m = IPV4.matchEntire(host) ?: return false
        val a = m.groupValues[1].toInt()
        val b = m.groupValues[2].toInt()
        return a == 127 || a == 10 ||
            (a == 192 && b == 168) ||
            (a == 172 && b in 16..31) ||
            (a == 169 && b == 254)
    }

    /** 允许返回 null；不允许返回要展示的错误。 */
    fun check(url: String, protocol: ProtocolType, allowCleartext: Boolean): ModelError? {
        val m = HOST.find(url.trim()) ?: return null
        if (allowCleartext || protocol == ProtocolType.OLLAMA || isPrivateHost(m.groupValues[1])) return null
        return ModelError(
            ModelErrorKind.CLEARTEXT_BLOCKED,
            "不允许使用 http（明文）地址。请改用 https，或在设置里打开「允许 http」。\n请求地址：${Redactor.redactUrl(url, null)}",
            url,
        )
    }
}

/** HTTP 429 / 5xx 的退避重试（SPEC 九：指数退避，最多 2 次）。 */
object RetryPolicy {
    const val MAX_RETRIES = 2

    fun shouldRetry(status: Int, attempt: Int): Boolean =
        attempt < MAX_RETRIES && (status == 429 || status in 500..599)

    /** attempt 从 0 开始：1000ms、2000ms。 */
    fun backoffMs(attempt: Int): Long = 1000L shl attempt
}

object CostCalculator {
    /** 缺 usage 或缺单价都返回 null，不用 0 冒充。 */
    fun cost(usage: Usage?, inputPricePerM: Double?, outputPricePerM: Double?): Double? {
        if (usage == null || inputPricePerM == null || outputPricePerM == null) return null
        val input = usage.inputTokens ?: return null
        val output = usage.outputTokens ?: return null
        return (input * inputPricePerM + output * outputPricePerM) / 1_000_000.0
    }
}
