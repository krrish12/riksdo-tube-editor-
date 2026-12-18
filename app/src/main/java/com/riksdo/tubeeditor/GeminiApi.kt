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
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    suspend fun createStoryboard(
        prompt: String,
        language: String,
        durationSeconds: Int,
        aspectRatio: String,
        inputMode: String
    ): StoryboardResult = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("prompt", prompt)
            .put("language", language)
            .put("durationSeconds", durationSeconds)
            .put("aspectRatio", aspectRatio)
            .put("inputMode", inputMode.lowercase().replace(" ", "_"))

        val request = Request.Builder()
            .url("${BuildConfig.BACKEND_BASE_URL.trimEnd('/')}/api/v1/ai/storyboard")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            val responseText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching { JSONObject(responseText).optString("detail") }
                    .getOrDefault("")
                throw IOException(message.ifBlank { "Backend error (${response.code}). Check backend URL and Gemini configuration." })
            }
            val result = JSONObject(responseText)
            StoryboardResult(
                json = result.optString("storyboardJson"),
                model = result.optString("model", "Gemini")
            )
        }
    }
}