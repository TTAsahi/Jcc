package com.example.phoneagent.core.model

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.util.Base64

fun interface UsageSink {
    suspend fun record(record: UsageRecord)
}

data class ConnectivityReport(
    val ok: Boolean,
    val message: String,
    /** 已尝试的请求地址（脱敏）。 */
    val triedUrls: List<String>,
    /** 探测到可用的备选 baseUrl；非 null 时 UI 提供「一键写回」。 */
    val workingBaseUrl: String?,
    val latencyMs: Long?,
    val error: ModelError?,
)

data class ModelListResult(val models: List<String>, val error: ModelError?)

/**
 * 统一的模型客户端：decide / complete / stream 共用同一套 Adapter、ProviderConfig、记账与重试。
 * 本类不含任何 Android 依赖；传输层与用量落库都通过接口注入。
 */
class ModelClient(
    private val provider: ProviderConfig,
    private val apiKey: String?,
    private val params: RoleParams,
    private val role: Role?,
    private val transport: Transport,
    private val allowCleartext: Boolean,
    private val usageSink: UsageSink,
    private val layoutClassifier: (ModelAction) -> Boolean = { false },
    private val clock: () -> Long = { System.currentTimeMillis() },
) : VisionClient {

    private class Exchange(val text: String, val usage: Usage?, val ignoredPaths: List<String>)

    // ---------------------------------------------------------------- decide

    override suspend fun decide(req: DecisionRequest): DecisionResult {
        val started = clock()
        if (!provider.supportsVision) {
            return failedDecision(
                ModelError.badConfig("该 Provider 没有开启「支持图片输入」，无法读图决策。"),
                "", null, clock() - started,
            )
        }
        val prompt = PromptBuilder.build(req)
        val image = ImagePayload(Base64.getEncoder().encodeToString(req.imageJpeg))
        val modelReq = ModelRequest(
            system = prompt.system,
            turns = listOf(ChatTurn(TurnRole.USER, prompt.user, listOf(image))),
            requireJson = req.requireJson,
        )
        val timeoutSec = req.timeoutSec ?: params.timeoutSec

        var attempt = 0
        var lastText = ""
        var lastUsage: Usage? = null
        while (true) {
            val ex = try {
                exchange(provider, modelReq, params.toRequestParams(), timeoutSec, "decide")
            } catch (e: ModelException) {
                return failedDecision(e.error, lastText, lastUsage, clock() - started)
            }
            lastText = ex.text
            lastUsage = ex.usage
            val parsed = ActionParser.parse(ex.text, req.coordinateMode, req.sentWidth, req.sentHeight, layoutClassifier)
            if (parsed.parseErrors.isEmpty()) {
                val mapped = parsed.actions.map {
                    CoordinateMapper.mapAction(
                        it, req.coordinateMode, req.sentWidth, req.sentHeight, req.originalWidth, req.originalHeight,
                    )
                }
                return DecisionResult(
                    actions = parsed.actions,
                    actionsOriginal = mapped,
                    thought = parsed.thought,
                    confidence = parsed.confidence,
                    rawText = ex.text,
                    usage = ex.usage,
                    latencyMs = clock() - started,
                    warnings = parsed.warnings,
                    truncated = parsed.truncated,
                    error = null,
                )
            }
            if (attempt < MAX_PARSE_RETRIES) {
                attempt++
                continue
            }
            // 重试后仍有非法内容：整步跳过（不执行半截计划），按 parse_error 记录
            val detail = parsed.parseErrors.joinToString("；")
            return DecisionResult(
                actions = emptyList(),
                actionsOriginal = emptyList(),
                thought = parsed.thought,
                confidence = parsed.confidence,
                rawText = ex.text,
                usage = ex.usage,
                latencyMs = clock() - started,
                warnings = parsed.warnings,
                truncated = parsed.truncated,
                error = ModelError(
                    ModelErrorKind.PARSE_ERROR,
                    "模型输出无法解析（已重试 $MAX_PARSE_RETRIES 次）：$detail",
                    detail = detail,
                ),
            )
        }
    }

    private fun failedDecision(error: ModelError, raw: String, usage: Usage?, latency: Long) = DecisionResult(
        actions = emptyList(),
        actionsOriginal = emptyList(),
        thought = null,
        confidence = null,
        rawText = raw,
        usage = usage,
        latencyMs = latency,
        warnings = emptyList(),
        truncated = false,
        error = error,
    )

    // -------------------------------------------------------------- complete

    /** 纯文本或带图的一次性请求（所有角色共用）。失败时返回 error，不抛出。 */
    suspend fun complete(req: ModelRequest, timeoutSec: Int? = null): CompleteResult {
        val started = clock()
        return try {
            val ex = exchange(provider, req, params.toRequestParams(), timeoutSec ?: params.timeoutSec, "complete")
            CompleteResult(ex.text, ex.usage, clock() - started, null)
        } catch (e: ModelException) {
            CompleteResult("", null, clock() - started, e.error)
        }
    }

    // ---------------------------------------------------------------- stream

    /** 流式输出（仅首页助手使用）。出错时在流里抛 ModelException。 */
    fun stream(req: ModelRequest, timeoutSec: Int? = null): Flow<StreamEvent> = flow {
        val started = clock()
        var lastUsage: Usage? = null
        var failure: ModelError? = null
        try {
            if (!provider.enabled) throw ModelException(ModelError.badConfig("该 Provider 已停用。"))
            if (!provider.supportsStreaming) {
                throw ModelException(ModelError.badConfig("该 Provider 没有开启「支持流式输出」。"))
            }
            UrlResolver.validate(provider)?.let { throw ModelException(ModelError.badConfig(it)) }
            val built = RequestBuilders.build(provider, apiKey, params.toRequestParams(), req, stream = true)
            CleartextPolicy.check(built.url, provider.protocol, allowCleartext)?.let { throw ModelException(it) }
            val decoder = StreamDecoders.create(provider.protocol)
            transport.streamLines(built, timeoutSec ?: params.timeoutSec).collect { line ->
                for (event in decoder.feed(line)) {
                    if (event is StreamEvent.UsageUpdate) lastUsage = event.usage
                    emit(event)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ModelException) {
            failure = e.error
            throw e
        } catch (e: HttpStatusException) {
            val translated = ErrorTranslator.fromHttp(e.status, e.body, safeUrl(req), apiKey)
            failure = translated
            throw ModelException(translated)
        } catch (e: Exception) {
            val translated = ErrorTranslator.fromThrowable(e, safeUrl(req), apiKey)
            failure = translated
            throw ModelException(translated)
        } finally {
            withContext(NonCancellable) {
                record(provider, "stream", lastUsage, clock() - started, failure == null, failure?.typeTag)
            }
        }
    }

    private fun safeUrl(req: ModelRequest): String =
        try {
            UrlResolver.streamUrl(provider)
        } catch (e: Exception) {
            ""
        }

    // ----------------------------------------------------------- 连通性 / 模型列表

    /**
     * 测试连通性：发一个极小的请求。OpenAI 兼容协议遇到 404/405 时自动探测备选 baseUrl
     * （补 /v1 或去掉末尾 /v1），成功则返回 workingBaseUrl 供「一键写回」。
     */
    suspend fun testConnection(): ConnectivityReport {
        val started = clock()
        val ping = ModelRequest(system = null, turns = listOf(ChatTurn(TurnRole.USER, "hi")))
        val smallParams = RequestParams(maxTokens = PROBE_MAX_TOKENS, temperature = params.temperature)
        val tried = mutableListOf<String>()

        fun urlOf(cfg: ProviderConfig): String =
            Redactor.redactUrl(UrlResolver.chatUrl(cfg), apiKey)

        tried.add(urlOf(provider))
        val firstError: ModelError = try {
            exchange(provider, ping, smallParams, params.timeoutSec, "probe")
            return ConnectivityReport(true, "连通成功。", tried, null, clock() - started, null)
        } catch (e: ModelException) {
            e.error
        }
        val status = firstError.httpStatus
        val canProbe = provider.protocol == ProtocolType.OPENAI &&
            (status == 404 || status == 405) &&
            !provider.chatPath.trim().startsWith("http", ignoreCase = true)
        if (canProbe) {
            for (candidate in UrlResolver.probeBaseCandidates(provider.baseUrl)) {
                val alt = provider.copy(baseUrl = candidate)
                tried.add(urlOf(alt))
                try {
                    exchange(alt, ping, smallParams, params.timeoutSec, "probe")
                    return ConnectivityReport(
                        ok = true,
                        message = "连通成功，但 baseUrl 需要改为 $candidate。可以一键写回。",
                        triedUrls = tried,
                        workingBaseUrl = candidate,
                        latencyMs = clock() - started,
                        error = null,
                    )
                } catch (e: ModelException) {
                    // 继续试下一个；最终失败时展示第一次的错误
                }
            }
        }
        val message = buildString {
            append(firstError.message)
            if (tried.size > 1) {
                append("\n\n已尝试的地址：")
                tried.forEach { append("\n- ").append(it) }
            }
        }
        return ConnectivityReport(false, message, tried, null, null, firstError)
    }

    /** 拉取模型列表；失败不影响保存配置。 */
    suspend fun fetchModels(): ModelListResult {
        return try {
            UrlResolver.validate(provider)?.let { throw ModelException(ModelError.badConfig(it)) }
            val url = UrlResolver.modelsUrl(provider)
            CleartextPolicy.check(url, provider.protocol, allowCleartext)?.let { throw ModelException(it) }
            val built = RequestBuilders.buildGet(provider, apiKey, url)
            val res = send(built, params.timeoutSec)
            ModelListResult(ModelListParser.parse(provider.protocol, res.body), null)
        } catch (e: ModelException) {
            ModelListResult(emptyList(), e.error)
        }
    }

    // ------------------------------------------------------------------ 内部

    private suspend fun exchange(
        cfg: ProviderConfig,
        req: ModelRequest,
        p: RequestParams,
        timeoutSec: Int,
        kind: String,
    ): Exchange {
        val started = clock()
        var usage: Usage? = null
        try {
            if (!cfg.enabled) throw ModelException(ModelError.badConfig("该 Provider 已停用。"))
            UrlResolver.validate(cfg)?.let { throw ModelException(ModelError.badConfig(it)) }
            val built = RequestBuilders.build(cfg, apiKey, p, req, stream = false)
            CleartextPolicy.check(built.url, cfg.protocol, allowCleartext)?.let { throw ModelException(it) }
            val res = send(built, timeoutSec)
            val parsed = ResponseParsers.parse(cfg.protocol, res.body, built.url, apiKey)
            usage = parsed.usage
            record(cfg, kind, usage, clock() - started, true, null)
            return Exchange(parsed.text, parsed.usage, built.ignoredBodyPaths)
        } catch (e: ModelException) {
            record(cfg, kind, usage, clock() - started, false, e.error.typeTag)
            throw e
        }
    }

    /** 发送并对 429 / 5xx 做指数退避重试（最多 2 次）；非 2xx 与 HTML 响应都翻译成 ModelException。 */
    private suspend fun send(built: BuiltRequest, timeoutSec: Int): HttpResult {
        var attempt = 0
        while (true) {
            val res = try {
                transport.execute(built, timeoutSec)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ModelException) {
                throw e
            } catch (e: Exception) {
                throw ModelException(ErrorTranslator.fromThrowable(e, built.url, apiKey))
            }
            if (res.status in 200..299) {
                if (ErrorTranslator.looksLikeHtml(res.body)) {
                    throw ModelException(ErrorTranslator.htmlResponse(built.url, apiKey))
                }
                return res
            }
            if (RetryPolicy.shouldRetry(res.status, attempt)) {
                delay(RetryPolicy.backoffMs(attempt))
                attempt++
                continue
            }
            throw ModelException(ErrorTranslator.fromHttp(res.status, res.body, built.url, apiKey))
        }
    }

    private suspend fun record(
        cfg: ProviderConfig,
        kind: String,
        usage: Usage?,
        latencyMs: Long,
        success: Boolean,
        errorTag: String?,
    ) {
        usageSink.record(
            UsageRecord(
                timestampMs = clock(),
                providerId = cfg.id,
                providerName = cfg.name,
                modelId = cfg.modelId,
                roleKey = role?.name,
                kind = kind,
                inputTokens = usage?.inputTokens,
                outputTokens = usage?.outputTokens,
                reasoningTokens = usage?.reasoningTokens,
                latencyMs = latencyMs,
                cost = CostCalculator.cost(usage, cfg.inputPricePerM, cfg.outputPricePerM),
                success = success,
                errorTag = errorTag,
                reasoningTag = cfg.reasoningTag,
            ),
        )
    }

    companion object {
        /** SPEC 三：解析失败按配置重试 1 次，仍失败则跳过该步。 */
        const val MAX_PARSE_RETRIES = 1
        const val PROBE_MAX_TOKENS = 16
    }
}
