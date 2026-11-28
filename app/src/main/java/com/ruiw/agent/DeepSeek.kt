package com.ruiw.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object DeepSeek {
    private const val API_URL = "https://api.deepseek.com/chat/completions"
    private const val MODEL = "deepseek-chat"

    /** 发送一轮对话，返回 assistant 的 message 对象。 */
    suspend fun chat(apiKey: String, messages: JSONArray, tools: JSONArray): JSONObject {
        val request = withContext(Dispatchers.IO) {
            val payload = JSONObject()
                .put("model", MODEL)
                .put("messages", messages)
                .put("tools", tools)
                .put("tool_choice", "auto")
                .put("temperature", 0.3)
                .put("stream", false)

            Request.Builder()
                .url(API_URL)
                .header("Authorization", "Bearer $apiKey")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
        }

        val response = Http.api.newCall(request).await()

        return withContext(Dispatchers.IO) {
            response.use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException("DeepSeek API 错误：${resp.code}\n${text.take(2000)}")
                }
                JSONObject(text)
                    .getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
            }
        }
    }
}

/** 可取消的 OkHttp 调用：协程被取消时会取消网络请求。 */
private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            cont.resume(response)
        }
    })
    cont.invokeOnCancellation { cancel() }
}
