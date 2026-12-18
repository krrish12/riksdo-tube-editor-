package com.riksdo.tubeeditor

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class StoryboardResult(val json: String, val model: String)

class GeminiApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    private fun request(path: String, payload: JSONObject? = null): Request {
        val builder = Request.Builder()
            .url("${BuildConfig.BACKEND_BASE_URL.trimEnd('/')}$path")
        if (payload != null) builder.post(
            payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        )
        return builder.build()
    }

    private fun executeJson(request: Request): JSONObject {
        client.newCall(request).execute().use { response ->
            val responseText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching {
                    val json = JSONObject(responseText)
                    json.optString("detail").ifBlank { json.optJSONObject("error")?.optString("message").orEmpty() }
                }.getOrDefault("")
                throw IOException(message.ifBlank {
                    "Backend error (${response.code}). Check backend URL and provider configuration."
                })
            }
            return JSONObject(responseText)
        }
    }

    suspend fun createStoryboard(
        prompt: String, language: String, durationSeconds: Int,
        aspectRatio: String, inputMode: String
    ): StoryboardResult = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("prompt", prompt)
            .put("language", language)
            .put("durationSeconds", durationSeconds)
            .put("aspectRatio", aspectRatio)
            .put("inputMode", inputMode.lowercase().replace(" ", "_"))
        val result = executeJson(request("/api/v1/ai/storyboard", payload))
        StoryboardResult(result.optString("storyboardJson"), result.optString("model", "Gemini"))
    }

    suspend fun generateVideo(
        prompt: String, aspectRatio: String, durationSeconds: Int,
        imageBase64: String? = null, imageMimeType: String? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("prompt", prompt)
            .put("aspectRatio", aspectRatio)
            .put("durationSeconds", durationSeconds)
        if (imageBase64 != null) payload.put("imageBase64", imageBase64)
        if (imageMimeType != null) payload.put("imageMimeType", imageMimeType)
        executeJson(request("/api/v1/videos/generate", payload))
    }

    suspend fun checkVideo(interactionId: String): JSONObject = withContext(Dispatchers.IO) {
        val encoded = java.net.URLEncoder.encode(interactionId, Charsets.UTF_8.name())
        executeJson(request("/api/v1/videos/operations?name=$encoded"))
    }

    suspend fun downloadVideo(interactionId: String): ByteArray = withContext(Dispatchers.IO) {
        val encoded = java.net.URLEncoder.encode(interactionId, Charsets.UTF_8.name())
        client.newCall(request("/api/v1/videos/download?interactionId=$encoded")).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Video download failed (${response.code}).")
            response.body?.bytes() ?: throw IOException("Downloaded video was empty.")
        }
    }
}
