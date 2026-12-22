package com.example.phoneagent.core.model

import kotlinx.coroutines.flow.Flow

data class HttpResult(val status: Int, val body: String)

/** 传输层抽象：OkHttp 实现放在 net 包，单测里用假实现。 */
interface Transport {
    /** 非 2xx 也正常返回（由上层翻译）；网络层失败直接抛 IOException。 */
    suspend fun execute(req: BuiltRequest, timeoutSec: Int): HttpResult

    /** 逐行读取流式响应；非 2xx 抛 HttpStatusException。 */
    fun streamLines(req: BuiltRequest, timeoutSec: Int): Flow<String>
}
