package com.example.phoneagent.net

import com.example.phoneagent.core.model.BuiltRequest
import com.example.phoneagent.core.model.HttpResult
import com.example.phoneagent.core.model.HttpStatusException
import com.example.phoneagent.core.model.ModelError
import com.example.phoneagent.core.model.ModelErrorKind
import com.example.phoneagent.core.model.ModelException
import com.example.phoneagent.core.model.Transport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** OkHttp 传输实现。OkHttpClient 复用单例（SPEC 九）；网络与解码都在 IO 调度器。 */
class OkHttpTransport(
    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .build(),
) : Transport {

    override suspend fun execute(req: BuiltRequest, timeoutSec: Int): HttpResult =
        withContext(Dispatchers.IO) {
            val call = newCall(req, timeoutSec, total = true)
            call.await().use { response ->
                HttpResult(response.code, response.body?.string().orEmpty())
            }
        }

    override fun streamLines(req: BuiltRequest, timeoutSec: Int): Flow<String> = flow {
        val call = newCall(req, timeoutSec, total = false)
        val job = currentCoroutineContext()[Job]
        val handle = job?.invokeOnCompletion { call.cancel() }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw HttpStatusException(response.code, response.body?.string().orEmpty())
                }
                val source = response.body?.source() ?: return@use
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    emit(line)
                }
            }
        } finally {
            handle?.dispose()
        }
    }.flowOn(Dispatchers.IO)

    /** total=true 用整体超时（非流式）；流式只限制两次数据之间的读超时，避免长回复被整体超时截断。 */
    private fun newCall(req: BuiltRequest, timeoutSec: Int, total: Boolean): Call {
        val builder = try {
            Request.Builder().url(req.url)
        } catch (e: IllegalArgumentException) {
            throw ModelException(
                ModelError(ModelErrorKind.BAD_CONFIG, "请求地址不合法，请检查 baseUrl 与 chatPath。", detail = e.message),
            )
        }
        for ((k, v) in req.headers) builder.header(k, v)
        val body = req.body
        if (body != null) {
            builder.post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
        } else {
            builder.get()
        }
        val seconds = timeoutSec.coerceAtLeast(1).toLong()
        val client = baseClient.newBuilder()
            .readTimeout(seconds, TimeUnit.SECONDS)
            .writeTimeout(seconds, TimeUnit.SECONDS)
            .apply { if (total) callTimeout(seconds, TimeUnit.SECONDS) }
            .build()
        return client.newCall(builder.build())
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (cont.isCancelled) response.close() else cont.resume(response)
                }
            },
        )
    }
}
