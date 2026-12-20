package com.riksdo.tubeeditor

import android.os.Bundle
import android.net.Uri
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.io.FileInputStream

private val Ink = Color(0xFF101116)
private val Panel = Color(0xFF1B1D26)
private val Accent = Color(0xFF9B8CFF)

private data class SceneEdit(val originalIndex: Int, val durationSeconds: Int, val narration: String)

private fun parseSceneEdits(json: String): List<SceneEdit> = runCatching {
    val scenes = org.json.JSONObject(json).getJSONArray("scenes")
    (0 until scenes.length()).map { index ->
        val scene = scenes.getJSONObject(index)
        SceneEdit(index, scene.optInt("durationSeconds", 8).coerceIn(5, 15), scene.optString("narration"))
    }
}.getOrDefault(emptyList())

private fun applySceneEdits(json: String, edits: List<SceneEdit>): String {
    val root = org.json.JSONObject(json)
    val original = root.getJSONArray("scenes")
    val reordered = org.json.JSONArray()
    edits.forEach { edit ->
        val scene = original.getJSONObject(edit.originalIndex)
        scene.put("durationSeconds", edit.durationSeconds)
        reordered.put(scene)
    }
    root.put("scenes", reordered)
    return root.toString()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RiksdoApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RiksdoApp() {
    val context = LocalContext.current
    var idea by remember { mutableStateOf("") }
    var duration by remember { mutableFloatStateOf(60f) }
    var language by remember { mutableStateOf("Telugu") }
    var format by remember { mutableStateOf("9:16") }
    var mode by remember { mutableStateOf("Text to video") }
    var status by remember { mutableStateOf("Describe your video idea to get started.") }
    var storyboard by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var videoOperation by remember { mutableStateOf("") }
    var mergedVideoFile by remember { mutableStateOf<java.io.File?>(null) }
    var videoStatus by remember { mutableStateOf("") }
    var videoLoading by remember { mutableStateOf(false) }
    var clipDuration by remember { mutableFloatStateOf(8f) }
    var selectedImage by remember { mutableStateOf<Uri?>(null) }
    var selectedDrivingVideo by remember { mutableStateOf<Uri?>(null) }
    var selectedMusicUri by remember { mutableStateOf<Uri?>(null) }
    var sceneEdits by remember { mutableStateOf(emptyList<SceneEdit>()) }
    var scenePreviewFiles by remember { mutableStateOf(emptyList<java.io.File?>()) }
    var omniClipDuration by remember { mutableIntStateOf(8) }
    val scope = rememberCoroutineScope()
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        selectedImage = uri
    }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        selectedMusicUri = uri
    }
    val drivingVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        selectedDrivingVideo = uri
    }
    val saveVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri ->
        if (uri != null && mergedVideoFile != null) {
            videoLoading = true
            videoStatus = "Downloading your MP4…"
            scope.launch {
                try {
                    val destination = context.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("Could not open the selected save location.")
                    destination.use { output ->
                        val assembled = mergedVideoFile
                            ?: throw IllegalStateException("The generated MP4 is not available.")
                        if (!assembled.exists()) {
                            throw IllegalStateException("The generated MP4 file no longer exists. Generate the video again.")
                        }
                        FileInputStream(assembled).use { it.copyTo(output) }
                    }
                    videoStatus = "MP4 saved successfully."
                } catch (error: Exception) {
                    videoStatus = error.message ?: "Video download failed."
                } finally { videoLoading = false }
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Accent, background = Ink, surface = Panel,
        onBackground = Color.White, onSurface = Color.White
    )) {
        Scaffold(containerColor = Ink) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = Accent, shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Default.Movie, null, tint = Ink, modifier = Modifier.padding(11.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("RIKSDO", fontSize = 21.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                        Text("AI VIDEO STUDIO", color = Color.LightGray, fontSize = 11.sp, letterSpacing = 1.5.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    Icon(Icons.Default.Tune, contentDescription = "Settings", tint = Color.LightGray)
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Create something", fontSize = 29.sp, fontWeight = FontWeight.Bold)
                    Text("Turn your idea into a story, scenes and a video.", color = Color.LightGray)
                }

                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AutoAwesome, null, tint = Accent)
                            Spacer(Modifier.width(8.dp))
                            Text("Your video idea", fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedTextField(
                            value = idea, onValueChange = { idea = it },
                            modifier = Modifier.fillMaxWidth(), minLines = 4,
                            placeholder = { Text("Describe your video idea, story or topic…") },
                            shape = RoundedCornerShape(14.dp)
                        )
                        Text("Creation mode", color = Color.LightGray)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Text to video", "Image to video").forEach { item ->
                                FilterChip(selected = mode == item, onClick = { mode = item; if (item == "Text to video") selectedImage = null }, label = { Text(item) })
                            }
                        }
                        if (mode == "Image to video") {
                            OutlinedButton(onClick = { imagePicker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (selectedImage == null) "Choose reference image" else "Reference image selected")
                            }
                        }
                    }
                }

                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Video settings", fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Duration", color = Color.LightGray)
                            Spacer(Modifier.weight(1f))
                            Text("${duration.toInt()} sec", color = Accent, fontWeight = FontWeight.Bold)
                        }
                        Slider(value = duration, onValueChange = { duration = it }, valueRange = 15f..300f)
                        Text("Language", color = Color.LightGray)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            listOf("Telugu", "Hindi", "English").forEachIndexed { index, item ->
                                SegmentedButton(
                                    selected = language == item, onClick = { language = item },
                                    shape = SegmentedButtonDefaults.itemShape(index, 3)
                                ) { Text(item) }
                            }
                        }
                        Text("Aspect ratio", color = Color.LightGray)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("9:16", "16:9").forEach { item ->
                                FilterChip(selected = format == item, onClick = { format = item }, label = { Text(item) })
                            }
                        }
                    }
                }

                if (sceneEdits.isNotEmpty()) {
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Timeline editor", fontWeight = FontWeight.Bold)
                            Text("Reorder scenes and adjust each clip's duration before export.", color = Color.LightGray, fontSize = 12.sp)
                            sceneEdits.forEachIndexed { index, scene ->
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val previewFile = scenePreviewFiles.getOrNull(scene.originalIndex)
                                    if (previewFile != null && previewFile.exists()) {
                                        val bitmap = remember(previewFile.absolutePath, previewFile.lastModified()) {
                                            BitmapFactory.decodeFile(previewFile.absolutePath)?.asImageBitmap()
                                        }
                                        if (bitmap != null) {
                                            androidx.compose.foundation.Image(
                                                bitmap = bitmap,
                                                contentDescription = "Scene preview",
                                                modifier = Modifier.fillMaxWidth().height(150.dp),
                                                contentScale = androidx.compose.ui.layout.ContentScale.Crop
                                            )
                                        }
                                    } else {
                                        Surface(color = Color(0xFF292536), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().height(76.dp)) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text("Scene image preview appears during generation", color = Color.LightGray, fontSize = 11.sp)
                                            }
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("Scene ${index + 1}", fontWeight = FontWeight.SemiBold)
                                        Spacer(Modifier.weight(1f))
                                        Text("${scene.durationSeconds}s", color = Accent)
                                        TextButton(enabled = index > 0, onClick = {
                                            val updated = sceneEdits.toMutableList()
                                            val item = updated.removeAt(index)
                                            updated.add(index - 1, item)
                                            sceneEdits = updated
                                        }) { Text("↑") }
                                        TextButton(enabled = index < sceneEdits.lastIndex, onClick = {
                                            val updated = sceneEdits.toMutableList()
                                            val item = updated.removeAt(index)
                                            updated.add(index + 1, item)
                                            sceneEdits = updated
                                        }) { Text("↓") }
                                    }
                                    Slider(
                                        value = scene.durationSeconds.toFloat(),
                                        onValueChange = { value ->
                                            sceneEdits = sceneEdits.toMutableList().also {
                                                it[index] = scene.copy(durationSeconds = value.toInt())
                                            }
                                        },
                                        valueRange = 5f..15f,
                                        steps = 9
                                    )
                                    if (scene.narration.isNotBlank()) {
                                        Text(scene.narration, color = Color.LightGray, fontSize = 11.sp, maxLines = 2)
                                    }
                                }
                                if (index < sceneEdits.lastIndex) HorizontalDivider(color = Color.DarkGray)
                            }
                            Text("Total timeline: ${sceneEdits.sumOf { it.durationSeconds }} seconds", color = Accent, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                Button(
                    enabled = !loading,
                    onClick = {
                        if (idea.isBlank()) {
                            status = "Please enter a video idea first."
                        } else {
                            loading = true
                            storyboard = ""
                            status = "Asking Gemini to create your script and storyboard…"
                            scope.launch {
                                try {
                                    val result = GeminiApi().createStoryboard(
                                        idea.trim(), language, duration.toInt(), format, mode
                                    )
                                    storyboard = result.json
                                    sceneEdits = parseSceneEdits(result.json)
                                    scenePreviewFiles = emptyList()
                                    status = "Storyboard generated by ${result.model}. Scene previews appear as images are generated."
                                } catch (error: Exception) {
                                    status = error.message ?: "Could not connect to the AI backend."
                                } finally {
                                    loading = false
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    if (loading) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Default.AutoAwesome, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (loading) "Generating…" else "Generate script with Gemini", fontWeight = FontWeight.Bold)
                }

                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Storyboard MP4 fallback (animated images)", fontWeight = FontWeight.SemiBold)
                        Text("Riksdo asks a hosted image model to create each storyboard scene, then assembles the images into an MP4. No local GPU or worker setup is needed.", color = Color.LightGray, fontSize = 12.sp)
                        Text("Images are generated one scene at a time. If the free image provider is busy, Riksdo will retry automatically; generation time depends on provider availability.", color = Color.LightGray, fontSize = 11.sp)
                        Text("Diffusers worker inference (animated-image fallback)", fontWeight = FontWeight.SemiBold, color = Accent)
                        Text("Uses the configured Python Diffusers worker to generate scene images and assemble an MP4. It is not temporal AI video; a worker URL and suitable compute are required.", color = Color.LightGray, fontSize = 12.sp)
                        Button(enabled = !videoLoading && storyboard.isNotBlank(), onClick = {
                            videoLoading = true
                            mergedVideoFile = null
                            videoStatus = "Sending storyboard to the Diffusers worker…"
                            scope.launch {
                                try {
                                    val editedStoryboard = applySceneEdits(storyboard, sceneEdits)
                                    val output = java.io.File(context.cacheDir, "riksdo-diffusers-video.mp4")
                                    GeminiApi().runDiffusersInference(
                                        storyboardJson = editedStoryboard,
                                        aspectRatio = format,
                                        outputFile = output
                                    )
                                    mergedVideoFile = output
                                    videoStatus = "Diffusers worker MP4 is ready. Save it to your device."
                                } catch (error: Exception) {
                                    videoStatus = error.message ?: "Diffusers worker inference failed."
                                } finally {
                                    videoLoading = false
                                }
                            }
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (videoLoading) "Running Diffusers worker…" else "Generate with Diffusers worker")
                        }
                        Text("FOMM scene animation", fontWeight = FontWeight.SemiBold, color = Accent)
                        Text("Animate a selected still image using motion from a reference clip. Requires a configured GPU worker and pretrained checkpoint.", color = Color.LightGray, fontSize = 12.sp)
                        OutlinedButton(onClick = { drivingVideoPicker.launch("video/*") }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (selectedDrivingVideo == null) "Choose motion-reference video" else "Motion-reference video selected")
                        }
                        Button(enabled = !videoLoading && selectedImage != null && selectedDrivingVideo != null, onClick = {
                            videoLoading = true
                            mergedVideoFile = null
                            videoStatus = "Animating scene with FOMM…"
                            scope.launch {
                                try {
                                    val imageUri = selectedImage ?: throw IllegalStateException("Choose a scene image first.")
                                    val motionUri = selectedDrivingVideo ?: throw IllegalStateException("Choose a motion-reference video.")
                                    val imageFile = java.io.File(context.cacheDir, "fomm-source-image.png")
                                    context.contentResolver.openInputStream(imageUri)?.use { input ->
                                        imageFile.outputStream().use { input.copyTo(it) }
                                    } ?: throw IllegalStateException("Could not read the scene image.")
                                    val motionFile = java.io.File(context.cacheDir, "fomm-driving-video.mp4")
                                    context.contentResolver.openInputStream(motionUri)?.use { input ->
                                        motionFile.outputStream().use { input.copyTo(it) }
                                    } ?: throw IllegalStateException("Could not read the motion-reference video.")
                                    if (imageFile.length() > 25L * 1024 * 1024 || motionFile.length() > 25L * 1024 * 1024) {
                                        throw IllegalStateException("Each FOMM input must be 25 MB or smaller.")
                                    }
                                    val output = java.io.File(context.cacheDir, "riksdo-fomm-animated.mp4")
                                    GeminiApi().animateFommScene(imageFile, motionFile, output)
                                    mergedVideoFile = output
                                    videoStatus = "FOMM animated scene is ready. Save the MP4 to your device."
                                } catch (error: Exception) {
                                    videoStatus = error.message ?: "FOMM animation failed."
                                } finally {
                                    videoLoading = false
                                }
                            }
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (videoLoading) "Animating scene…" else "Animate scene with FOMM")
                        }
                        Text("Gemini Omni 1.2 Flash — real AI video", fontWeight = FontWeight.SemiBold, color = Accent)
                        Text("Generate a moving video clip with native model audio. Choose a reference image above for image-to-video, or leave it in text mode.", color = Color.LightGray, fontSize = 12.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("AI clip length", color = Color.LightGray)
                            Spacer(Modifier.weight(1f))
                            Text("${omniClipDuration}s", color = Accent, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = omniClipDuration.toFloat(),
                            onValueChange = { omniClipDuration = it.toInt() },
                            valueRange = 3f..15f,
                            steps = 11
                        )
                        Button(enabled = !videoLoading && idea.isNotBlank(), onClick = {
                            if (mode == "Image to video" && selectedImage == null) {
                                videoStatus = "Choose a reference image for image-to-video generation."
                            } else {
                                videoLoading = true
                                mergedVideoFile = null
                                videoStatus = "Generating a real AI video clip with Gemini Omni 1.2 Flash…"
                                scope.launch {
                                    try {
                                        val imageBase64 = selectedImage?.let { uri ->
                                            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                                ?: throw IllegalStateException("Could not read the selected reference image.")
                                            if (bytes.size > 10 * 1024 * 1024) throw IllegalStateException("Choose a reference image smaller than 10 MB.")
                                            Base64.encodeToString(bytes, Base64.NO_WRAP)
                                        }
                                        val mimeType = selectedImage?.let { context.contentResolver.getType(it) } ?: "image/jpeg"
                                        val result = GeminiApi().generateOmniVideo(
                                            prompt = idea.trim(),
                                            imageBase64 = imageBase64,
                                            imageMimeType = mimeType,
                                            durationSeconds = omniClipDuration,
                                            aspectRatio = format
                                        )
                                        val encoded = result.optString("videoBase64")
                                        if (encoded.isBlank()) throw IllegalStateException("Gemini Omni did not return an MP4 video.")
                                        val videoBytes = Base64.decode(encoded, Base64.DEFAULT)
                                        if (videoBytes.isEmpty()) throw IllegalStateException("Gemini Omni returned an empty video.")
                                        val output = java.io.File(context.cacheDir, "riksdo-omni-video.mp4")
                                        output.writeBytes(videoBytes)
                                        mergedVideoFile = output
                                        videoStatus = "Gemini Omni video is ready. Save the MP4 to your device."
                                    } catch (error: Exception) {
                                        videoStatus = error.message ?: "Gemini Omni video generation failed."
                                    } finally {
                                        videoLoading = false
                                    }
                                }
                            }
                        }, modifier = Modifier.fillMaxWidth()) {
                            if (videoLoading) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Default.AutoAwesome, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (videoLoading) "Generating real AI video…" else "Generate real AI video")
                        }
                        if (videoStatus.isNotBlank()) Text(videoStatus, color = Accent, fontSize = 12.sp)
                        OutlinedButton(onClick = { musicPicker.launch("audio/*") }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.MusicNote, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (selectedMusicUri == null) "Choose background music" else "Background music selected")
                        }
                        Button(enabled = !videoLoading && storyboard.isNotBlank(), onClick = {
                            videoLoading = true
                            videoOperation = ""
                            mergedVideoFile = null
                            videoStatus = "Starting AI image generation…"
                            scope.launch {
                                try {
                                    val api = GeminiApi()
                                    val editedStoryboard = applySceneEdits(storyboard, sceneEdits)
                                    val musicBase64 = selectedMusicUri?.let { uri ->
                                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                            ?: throw IllegalStateException("Could not read the selected music file.")
                                        if (bytes.size > 15 * 1024 * 1024) throw IllegalStateException("Choose a music file smaller than 15 MB.")
                                        Base64.encodeToString(bytes, Base64.NO_WRAP)
                                    }
                                    val started = api.startStoryboardRender(editedStoryboard, format, language, musicBase64)
                                    val jobId = started.optString("jobId")
                                    if (jobId.isBlank()) throw IllegalStateException("Backend did not return a render job ID.")
                                    videoOperation = jobId
                                    var finished = false
                                    var attempts = 0
                                    while (!finished && attempts < 180) {
                                        kotlinx.coroutines.delay(2_000)
                                        attempts++
                                        val state = api.checkStoryboardRender(jobId)
                                        val completed = state.optInt("completedScenes")
                                        val total = state.optInt("totalScenes")
                                        // Publish each thumbnail immediately. A single unavailable preview
                                        // must not stop the render-status polling or hide earlier images.
                                        var previewIndex = scenePreviewFiles.size
                                        while (previewIndex < completed) {
                                            try {
                                                val file = api.downloadScenePreview(jobId, previewIndex, context.cacheDir)
                                                val previews = scenePreviewFiles.toMutableList()
                                                while (previews.size <= previewIndex) previews.add(null)
                                                previews[previewIndex] = file
                                                scenePreviewFiles = previews.toList()
                                            } catch (_: Exception) {
                                                // The next status poll retries this scene preview.
                                                break
                                            }
                                            previewIndex++
                                        }
                                        videoStatus = state.optString("message").ifBlank {
                                            "Generating scene images: $completed of $total…"
                                        }
                                        when (state.optString("status")) {
                                            "SUCCEEDED" -> {
                                                mergedVideoFile = api.downloadStoryboardRender(jobId, context.cacheDir)
                                                videoStatus = "Your MP4 is ready. Save it to your device."
                                                finished = true
                                            }
                                            "FAILED" -> throw IllegalStateException(state.optString("error").ifBlank { "AI image generation failed." })
                                        }
                                    }
                                    if (!finished) throw IllegalStateException("Rendering is still running. Try again later.")
                                } catch (error: Exception) {
                                    videoStatus = error.message ?: "AI video generation failed."
                                } finally { videoLoading = false }
                            }
                        }, modifier = Modifier.fillMaxWidth()) {
                            if (videoLoading) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Movie, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (videoLoading) "Building storyboard MP4…" else "Build storyboard MP4 (animated images)")
                        }
                        if (mergedVideoFile != null) {
                            Button(enabled = !videoLoading, onClick = { saveVideoPicker.launch("riksdo-video.mp4") }, modifier = Modifier.fillMaxWidth()) { Text("Save MP4") }
                        }
                        if (videoStatus.isNotBlank()) Text(videoStatus, color = Accent, fontSize = 12.sp)
                    }
                }

                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Studio workflow", fontWeight = FontWeight.SemiBold)
                        StudioStep("1", "Gemini script & scene prompts")
                        StudioStep("2", "Visuals, voice and music")
                        StudioStep("3", "Timeline editing & MP4 export")
                        Text(status, color = Accent, fontSize = 13.sp)
                    }
                }
                if (storyboard.isNotBlank()) {
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Your Gemini storyboard", fontWeight = FontWeight.Bold)
                            Text(storyboard, color = Color.White, fontSize = 13.sp)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    NavigationItem(Icons.Default.Movie, "Create", true)
                    NavigationItem(Icons.Default.MusicNote, "Audio", false)
                    NavigationItem(Icons.Default.Tune, "Projects", false)
                }
            }
        }
    }
}

@Composable
private fun StudioStep(number: String, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(color = Accent.copy(alpha = 0.18f), shape = RoundedCornerShape(8.dp)) {
            Text(number, color = Accent, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Text(label, color = Color.LightGray, fontSize = 14.sp)
    }
}

@Composable
private fun NavigationItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, selected: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = if (selected) Accent else Color.Gray)
        Text(label, color = if (selected) Accent else Color.Gray, fontSize = 11.sp)
    }
}