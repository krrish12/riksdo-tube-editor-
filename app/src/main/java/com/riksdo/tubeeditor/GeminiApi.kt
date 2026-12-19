package com.riksdo.tubeeditor

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class StoryboardResult(val json: String, val model: String)

class GeminiApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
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
                    json.optString("detail").ifBlank {
                        json.optJSONObject("error")?.optString("message").orEmpty()
                    }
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
        val encoded = URLEncoder.encode(interactionId, Charsets.UTF_8.name())
        executeJson(request("/api/v1/videos/operations?name=$encoded"))
    }

    suspend fun downloadVideo(interactionId: String): ByteArray = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(interactionId, Charsets.UTF_8.name())
        client.newCall(request("/api/v1/videos/download?interactionId=$encoded")).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Video download failed (${response.code}).")
            response.body?.bytes() ?: throw IOException("Downloaded video was empty.")
        }
    }


    suspend fun startStoryboardRender(storyboardJson: String, aspectRatio: String): JSONObject = withContext(Dispatchers.IO) {
        val storyboard = try { JSONObject(storyboardJson) }
            catch (error: Exception) { throw IOException("Storyboard JSON is invalid.") }
        val payload = JSONObject().put("storyboard", storyboard).put("aspectRatio", aspectRatio)
        executeJson(request("/api/v1/videos/storyboard-render", payload))
    }

    suspend fun checkStoryboardRender(jobId: String): JSONObject = withContext(Dispatchers.IO) {
        executeJson(request("/api/v1/videos/storyboard-render/$jobId"))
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

    suspend fun generateWithLocalWorker(
        workerUrl: String, workerToken: String, storyboardJson: String,
        aspectRatio: String, cacheDir: File
    ): File = withContext(Dispatchers.IO) {
        val base = workerUrl.trim().trimEnd('/')
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            throw IOException("Enter a valid worker URL beginning with http:// or https://.")
        }
        val storyboard = try { JSONObject(storyboardJson) }
            catch (error: Exception) { throw IOException("Storyboard JSON is invalid.") }
        val payload = JSONObject().put("storyboard", storyboard)
            .put("aspectRatio", aspectRatio).put("fps", 24).put("device", "auto")
        val builder = Request.Builder().url("$base/generate")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (workerToken.isNotBlank()) builder.header("Authorization", "Bearer $workerToken")
        val workerClient = client.newBuilder().readTimeout(30, TimeUnit.MINUTES)
            .writeTimeout(2, TimeUnit.MINUTES).callTimeout(35, TimeUnit.MINUTES).build()
        workerClient.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                val detail = response.body?.string().orEmpty()
                throw IOException(detail.ifBlank { "Local worker failed (${response.code})." })
            }
            val body = response.body ?: throw IOException("Local worker returned an empty response.")
            val output = File(cacheDir, "riksdo-local-generated.mp4")
            FileOutputStream(output).use { destination -> body.byteStream().use { it.copyTo(destination) } }
            if (!output.exists() || output.length() == 0L) throw IOException("Worker returned an empty MP4.")
            output
        }
    }

    suspend fun generateFullProject(
        storyboardJson: String,
        language: String,
        aspectRatio: String,
        fallbackClipDuration: Int,
        imageBase64: String?,
        imageMimeType: String?,
        cacheDir: File,
        onProgress: (String) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val scenes = runCatching {
            JSONObject(storyboardJson).optJSONArray("scenes")
        }.getOrNull() ?: throw IOException("The storyboard has no readable scenes. Generate the script again.")
        if (scenes.length() < 2) {
            throw IOException("The storyboard needs at least 2 scenes. Generate the script again.")
        }
        if (scenes.length() > 20) {
            throw IOException("This project has more than 20 scenes. Shorten the storyboard before rendering.")
        }

        val sceneFiles = mutableListOf<File>()
        try {
            for (index in 0 until scenes.length()) {
                val scene = scenes.optJSONObject(index)
                    ?: throw IOException("Storyboard scene ${index + 1} is invalid.")
                val visual = scene.optString("visualPrompt").ifBlank {
                    scene.optString("description")
                }
                if (visual.isBlank()) throw IOException("Scene ${index + 1} has no visual prompt.")

                val narration = scene.optString("narration")
                val screenText = scene.optString("onScreenText")
                val camera = scene.optString("cameraDirection")
                val transition = scene.optString("transition")
                val scenePrompt = buildString {
                    append(visual)
                    append(". Use ").append(language).append(" for spoken narration and visible text.")
                    if (camera.isNotBlank()) append(". Camera direction: ").append(camera)
                    if (narration.isNotBlank()) append(". Spoken narration in the requested project language: ").append(narration)
                    if (screenText.isNotBlank()) append(". On-screen text: ").append(screenText)
                    if (transition.isNotBlank()) append(". Ending transition: ").append(transition)
                    append(". Maintain a polished cinematic style, coherent visual continuity, clear natural voice, and synchronized ambient audio.")
                }
                val sceneDuration = scene.optInt("durationSeconds", fallbackClipDuration).coerceIn(5, 15)
                withContext(Dispatchers.Main) {
                    onProgress("Generating scene ${index + 1} of ${scenes.length()} (${sceneDuration}s)…")
                }

                val started = generateVideo(
                    scenePrompt,
                    aspectRatio,
                    sceneDuration,
                    if (index == 0) imageBase64 else null,
                    if (index == 0) imageMimeType else null
                )
                val interactionId = started.optString("interactionId")
                if (interactionId.isBlank()) throw IOException("Gemini did not return an ID for scene ${index + 1}.")

                var ready = false
                var failure: String? = null
                var attempts = 0
                while (!ready && failure == null && attempts < 60) {
                    delay(8_000)
                    attempts++
                    val state = checkVideo(interactionId)
                    when (state.optString("status")) {
                        "SUCCEEDED" -> ready = true
                        "FAILED" -> failure = state.optString("error", "Scene ${index + 1} generation failed.")
                    }
                }
                if (failure != null) throw IOException(failure)
                if (!ready) throw IOException("Scene ${index + 1} is still processing. Try checking again later.")

                withContext(Dispatchers.Main) {
                    onProgress("Downloading scene ${index + 1} of ${scenes.length()}…")
                }
                val clip = downloadVideo(interactionId)
                if (clip.isEmpty()) throw IOException("Gemini returned an empty clip for scene ${index + 1}.")
                val clipFile = File(cacheDir, "riksdo-scene-${index + 1}.mp4")
                clipFile.writeBytes(clip)
                sceneFiles.add(clipFile)
            }

            withContext(Dispatchers.Main) { onProgress("Assembling ${sceneFiles.size} scenes into one MP4…") }
            mergeSceneFiles(sceneFiles, File(cacheDir, "riksdo-final-project.mp4"))
        } finally {
            sceneFiles.forEach { runCatching { it.delete() } }
        }
    }

    private fun mergeSceneFiles(clips: List<File>, output: File): File {
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
        clips.forEach { file ->
            multipart.addFormDataPart(
                "clips", file.name,
                file.asRequestBody("video/mp4".toMediaType())
            )
        }
        val mergeClient = client.newBuilder()
            .readTimeout(8, TimeUnit.MINUTES)
            .writeTimeout(8, TimeUnit.MINUTES)
            .callTimeout(9, TimeUnit.MINUTES)
            .build()
        val request = Request.Builder()
            .url("${BuildConfig.BACKEND_BASE_URL.trimEnd('/')}/api/v1/videos/merge")
            .post(multipart.build())
            .build()
        mergeClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val detail = response.body?.string().orEmpty()
                throw IOException(detail.ifBlank { "Video assembly failed (${response.code})." })
            }
            val body = response.body ?: throw IOException("Video assembly returned an empty response.")
            FileOutputStream(output).use { destination -> body.byteStream().use { it.copyTo(destination) } }
        }
        if (!output.exists() || output.length() == 0L) throw IOException("The assembled MP4 is empty.")
        return output
    }
}
