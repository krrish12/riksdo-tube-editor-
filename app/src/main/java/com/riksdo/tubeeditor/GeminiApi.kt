package com.riksdo.tubeeditor

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class StoryboardResult(val json: String, val model: String)

class GeminiApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .build()

    private val healthClient = client.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun request(path: String, payload: JSONObject? = null): Request {
        val builder = Request.Builder()
            .url("${BuildConfig.BACKEND_BASE_URL.trimEnd('/')}$path")
        if (payload != null) builder.post(
            payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        )
        return builder.build()
    }

    private fun executeJson(request: Request, http: OkHttpClient = client): JSONObject {
        http.newCall(request).execute().use { response ->
            val responseText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val structuredMessage = runCatching {
                    val json = JSONObject(responseText)
                    json.optString("detail").ifBlank {
                        json.optString("message").ifBlank {
                            json.optJSONObject("error")?.optString("message").orEmpty()
                        }
                    }
                }.getOrDefault("")
                val diagnostic = responseText.replace(Regex("\\s+"), " ").take(240)
                val detail = structuredMessage.ifBlank { diagnostic }
                val gatewayHint = if (response.code == 502 || response.code == 503 || response.code == 504) {
                    " Render may be waking from sleep or its upstream service may be unavailable."
                } else ""
                throw IOException(
                    "Backend HTTP ${response.code} at ${request.url.encodedPath}.$gatewayHint" +
                        if (detail.isNotBlank()) " Response: $detail" else ""
                )
            }
            return JSONObject(responseText)
        }
    }

    // Check the Render service before POSTing a job. GET is safe to retry; the POST is
    // deliberately not retried because a gateway timeout could otherwise create duplicate jobs.
    private suspend fun ensureRenderBackendReady() {
        var lastError: Exception? = null
        repeat(3) { attempt ->
            try {
                executeJson(request("/api/v1/videos/storyboard-render/health"), healthClient)
                return
            } catch (error: Exception) {
                lastError = error
                if (attempt < 2) delay(4_000)
            }
        }
        throw IOException(
            "Riksdo render backend did not become ready after 3 health checks. " +
                (lastError?.message ?: "Check the Render service and try again."),
            lastError
        )
    }

    // Gemini is used only to write the script and storyboard. It is not an image/video renderer.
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
        StoryboardResult(result.optString("storyboardJson"), result.optString("model", "AI"))
    }

    suspend fun generateOmniVideo(
        prompt: String,
        imageBase64: String?,
        imageMimeType: String?,
        durationSeconds: Int,
        aspectRatio: String,
        resolution: String = "720p"
    ): JSONObject = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("prompt", prompt)
            .put("durationSeconds", durationSeconds)
            .put("aspectRatio", aspectRatio)
            .put("resolution", resolution)
        if (!imageBase64.isNullOrBlank()) {
            payload.put("imageBase64", imageBase64)
            payload.put("imageMimeType", imageMimeType ?: "image/jpeg")
        }
        val omniClient = client.newBuilder()
            .readTimeout(5, TimeUnit.MINUTES)
            .callTimeout(6, TimeUnit.MINUTES)
            .build()
        executeJson(request("/api/v1/videos/omni/generate", payload), omniClient)
    }

    // Scene images are generated by the hosted free image provider on the backend.
    suspend fun startStoryboardRender(storyboardJson: String, aspectRatio: String, language: String, musicBase64: String? = null): JSONObject = withContext(Dispatchers.IO) {
        ensureRenderBackendReady()
        val storyboard = try { JSONObject(storyboardJson) }
            catch (error: Exception) { throw IOException("Storyboard JSON is invalid.", error) }
        val payload = JSONObject().put("storyboard", storyboard).put("aspectRatio", aspectRatio).put("language", language)
        if (!musicBase64.isNullOrBlank()) payload.put("musicBase64", musicBase64)
        executeJson(request("/api/v1/videos/storyboard-render", payload))
    }

    suspend fun checkStoryboardRender(jobId: String): JSONObject = withContext(Dispatchers.IO) {
        executeJson(request("/api/v1/videos/storyboard-render/$jobId"))
    }

    suspend fun downloadScenePreview(jobId: String, sceneIndex: Int, cacheDir: File): File = withContext(Dispatchers.IO) {
        val output = File(cacheDir, "riksdo-scene-${jobId.take(8)}-$sceneIndex.jpg")
        client.newCall(request("/api/v1/videos/storyboard-render/$jobId/scenes/$sceneIndex/preview")).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Scene preview $sceneIndex is not ready (${response.code}).")
            val body = response.body ?: throw IOException("Scene preview was empty.")
            FileOutputStream(output).use { destination -> body.byteStream().use { it.copyTo(destination) } }
        }
        if (!output.exists() || output.length() == 0L) throw IOException("Scene preview $sceneIndex is empty.")
        output
    }

    suspend fun downloadStoryboardRender(jobId: String, cacheDir: File): File = withContext(Dispatchers.IO) {
        val downloadClient = client.newBuilder().readTimeout(5, TimeUnit.MINUTES)
            .callTimeout(6, TimeUnit.MINUTES).build()
        val output = File(cacheDir, "riksdo-ai-video.mp4")
        downloadClient.newCall(request("/api/v1/videos/storyboard-render/$jobId/download")).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Video download failed (${response.code}).")
            val body = response.body ?: throw IOException("Video download was empty.")
            FileOutputStream(output).use { destination -> body.byteStream().use { it.copyTo(destination) } }
        }
        if (!output.exists() || output.length() == 0L) throw IOException("The generated MP4 is empty.")
        output
    }

    // Upload one scene image and its motion-reference clip to the server-side FOMM worker.
    suspend fun animateFommScene(sourceImage: File, drivingVideo: File, output: File): File =
        withContext(Dispatchers.IO) {
            if (!sourceImage.isFile || sourceImage.length() == 0L) {
                throw IOException("The selected scene image is missing or empty.")
            }
            if (!drivingVideo.isFile || drivingVideo.length() == 0L) {
                throw IOException("The selected motion-reference video is missing or empty.")
            }
            val imageType = when (sourceImage.extension.lowercase()) {
                "png" -> "image/png"
                "webp" -> "image/webp"
                else -> "image/jpeg"
            }.toMediaType()
            val videoType = when (drivingVideo.extension.lowercase()) {
                "mov" -> "video/quicktime"
                "avi" -> "video/x-msvideo"
                "webm" -> "video/webm"
                else -> "video/mp4"
            }.toMediaType()
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("source_image", sourceImage.name, sourceImage.asRequestBody(imageType))
                .addFormDataPart("driving_video", drivingVideo.name, drivingVideo.asRequestBody(videoType))
                .build()
            val callClient = client.newBuilder()
                .readTimeout(11, TimeUnit.MINUTES)
                .writeTimeout(3, TimeUnit.MINUTES)
                .callTimeout(12, TimeUnit.MINUTES)
                .build()
            val callRequest = Request.Builder()
                .url("${BuildConfig.BACKEND_BASE_URL.trimEnd('/')}/api/v1/videos/fomm/animate")
                .post(multipart)
                .build()
            callClient.newCall(callRequest).execute().use { response ->
                if (!response.isSuccessful) {
                    val detail = response.body?.string().orEmpty().replace(Regex("\\\\s+"), " ").take(400)
                    throw IOException("FOMM backend HTTP ${response.code}: ${detail.ifBlank { response.message }}")
                }
                val body = response.body ?: throw IOException("FOMM worker returned an empty response.")
                output.outputStream().use { destination -> body.byteStream().use { it.copyTo(destination) } }
            }
            if (!output.isFile || output.length() == 0L) {
                throw IOException("FOMM worker returned an empty MP4.")
            }
            output
        }

    // Calls the backend inference proxy; model weights and inference stay on the Python worker.
    suspend fun runDiffusersInference(
        storyboardJson: String,
        aspectRatio: String,
        outputFile: File,
        model: String = "Wan-AI/Wan2.1-T2V-1.3B-Diffusers",
        device: String = "auto"
    ): File = withContext(Dispatchers.IO) {
        val storyboard = try { JSONObject(storyboardJson) }
            catch (error: Exception) { throw IOException("Storyboard JSON is invalid.", error) }
        val payload = JSONObject()
            .put("storyboard", storyboard)
            .put("aspectRatio", aspectRatio)
            .put("fps", 24)
            .put("model", model)
            .put("device", device)
        val inferenceClient = client.newBuilder()
            .readTimeout(12, TimeUnit.MINUTES)
            .writeTimeout(2, TimeUnit.MINUTES)
            .callTimeout(13, TimeUnit.MINUTES)
            .build()
        val callRequest = request("/api/v1/videos/inference/generate", payload)
            .newBuilder().header("Accept", "video/mp4").build()
        inferenceClient.newCall(callRequest).execute().use { response ->
            if (!response.isSuccessful) {
                val detail = response.body?.string().orEmpty()
                    .replace(Regex("\\\\s+"), " ").take(400)
                throw IOException("Inference backend HTTP ${response.code}: ${detail.ifBlank { response.message }}")
            }
            val body = response.body ?: throw IOException("Inference worker returned an empty MP4.")
            outputFile.outputStream().use { destination ->
                body.byteStream().use { it.copyTo(destination) }
            }
        }
        if (!outputFile.isFile || outputFile.length() == 0L) {
            throw IOException("Inference worker returned an empty MP4.")
        }
        outputFile
    }

}
