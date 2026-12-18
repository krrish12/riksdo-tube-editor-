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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.io.FileInputStream

private val Ink = Color(0xFF101116)
private val Panel = Color(0xFF1B1D26)
private val Accent = Color(0xFF9B8CFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RiksdoApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RiksdoApp() {
    var idea by remember { mutableStateOf("") }
    var duration by remember { mutableFloatStateOf(60f) }
    var language by remember { mutableStateOf("Telugu") }
    var format by remember { mutableStateOf("9:16") }
    var mode by remember { mutableStateOf("Text to video") }
    var status by remember { mutableStateOf("Describe your video idea to get started.") }
    var storyboard by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var videoOperation by remember { mutableStateOf("") }
    var videoFileId by remember { mutableStateOf("") }
    var mergedVideoFile by remember { mutableStateOf<java.io.File?>(null) }
    var videoStatus by remember { mutableStateOf("") }
    var videoLoading by remember { mutableStateOf(false) }
    var clipDuration by remember { mutableFloatStateOf(8f) }
    var selectedImage by remember { mutableStateOf<Uri?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        selectedImage = uri
    }
    val saveVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri ->
        if (uri != null && (videoFileId.isNotBlank() || mergedVideoFile != null)) {
            videoLoading = true
            videoStatus = "Downloading your MP4…"
            scope.launch {
                try {
                    val destination = context.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("Could not open the selected save location.")
                    destination.use { output ->
                        val assembled = mergedVideoFile
                        if (assembled != null && assembled.exists()) {
                            FileInputStream(assembled).use { it.copyTo(output) }
                        } else {
                            output.write(GeminiApi().downloadVideo(videoFileId))
                        }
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
                                    status = "Storyboard generated by ${result.model}."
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
                        Text("Generate a video clip with Gemini Omni", fontWeight = FontWeight.SemiBold)
                        Text("Gemini Omni creates short clips (5–15 seconds). Your longer duration setting is used for the storyboard plan.", color = Color.LightGray, fontSize = 12.sp)
                        if (mode == "Image to video") {
                            OutlinedButton(onClick = { imagePicker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (selectedImage == null) "Choose starting image" else "Change starting image")
                            }
                            selectedImage?.let { Text("Starting image selected", color = Accent, fontSize = 12.sp) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Clip duration", color = Color.LightGray)
                            Spacer(Modifier.weight(1f))
                            Text("${clipDuration.toInt()} sec", color = Accent, fontWeight = FontWeight.Bold)
                        }
                        Slider(value = clipDuration, onValueChange = { clipDuration = it }, valueRange = 5f..15f)
                        Button(
                            enabled = !videoLoading && idea.isNotBlank() && (mode != "Image to video" || selectedImage != null),
                            onClick = {
                                videoLoading = true
                                videoFileId = ""
                                mergedVideoFile = null
                                videoStatus = "Submitting prompt to Gemini Omni…"
                                scope.launch {
                                    try {
                                        var imageB64: String? = null
                                        var mimeType: String? = null
                                        selectedImage?.let { uri ->
                                            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                                ?: throw IllegalStateException("Could not read the selected image.")
                                            if (bytes.size > 8 * 1024 * 1024) throw IllegalArgumentException("Choose an image under 8 MB.")
                                            imageB64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                                            mimeType = context.contentResolver.getType(uri) ?: "image/jpeg"
                                        }
                                        val creativePrompt = buildString {
                                            append(idea.trim())
                                            append(". Create a cinematic video in $language with expressive natural narration, synchronized sound effects, and suitable background music. Use a professional, warm voice rather than robotic text reading.")
                                            if (storyboard.isNotBlank()) {
                                                append("\nStoryboard guidance: ")
                                                append(storyboard.take(6000))
                                            }
                                        }
                                        val result = GeminiApi().generateVideo(
                                            creativePrompt, format, clipDuration.toInt(), imageB64, mimeType
                                        )
                                        videoOperation = result.optString("interactionId")
                                        videoStatus = "Gemini video job started. Check status while it renders."
                                    } catch (error: Exception) {
                                        videoStatus = error.message ?: "Gemini video request failed."
                                    } finally { videoLoading = false }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (videoLoading) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Default.Movie, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (videoLoading) "Starting video…" else "Generate video with Gemini")
                        }
                        if (storyboard.isNotBlank()) {
                            Text(
                                "Full project rendering sends one Gemini video request per storyboard scene. Provider usage charges may apply.",
                                color = Color.LightGray, fontSize = 11.sp
                            )
                            Button(
                                enabled = !videoLoading,
                                onClick = {
                                    videoLoading = true
                                    videoOperation = ""
                                    videoFileId = ""
                                    mergedVideoFile = null
                                    videoStatus = "Preparing your scene-by-scene render…"
                                    scope.launch {
                                        try {
                                            var imageB64: String? = null
                                            var mimeType: String? = null
                                            if (mode == "Image to video" && selectedImage != null) {
                                                val bytes = context.contentResolver.openInputStream(selectedImage!!)?.use { it.readBytes() }
                                                    ?: throw IllegalStateException("Could not read the selected image.")
                                                if (bytes.size > 8 * 1024 * 1024) {
                                                    throw IllegalArgumentException("Choose an image under 8 MB.")
                                                }
                                                imageB64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                                                mimeType = context.contentResolver.getType(selectedImage!!) ?: "image/jpeg"
                                            }
                                            val finalFile = GeminiApi().generateFullProject(
                                                storyboard, language, format, clipDuration.toInt(),
                                                imageB64, mimeType, context.cacheDir
                                            ) { progress -> videoStatus = progress }
                                            mergedVideoFile = finalFile
                                            videoStatus = "Your assembled project is ready. Save the MP4 to your device."
                                        } catch (error: Exception) {
                                            videoStatus = error.message ?: "Full project generation failed."
                                        } finally {
                                            videoLoading = false
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (videoLoading) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                else Icon(Icons.Default.Movie, null)
                                Spacer(Modifier.width(8.dp))
                                Text(if (videoLoading) "Rendering full project…" else "Generate full storyboard video")
                            }
                        }
                        if (videoOperation.isNotBlank()) {
                            OutlinedButton(
                                enabled = !videoLoading,
                                onClick = {
                                    videoLoading = true
                                    scope.launch {
                                        try {
                                            val result = GeminiApi().checkVideo(videoOperation)
                                            videoStatus = result.optString("message", result.optString("status"))
                                            videoFileId = if (result.optBoolean("downloadReady")) videoOperation else ""
                                            mergedVideoFile = null
                                            if (result.optString("status") == "FAILED") {
                                                videoStatus = result.optString("error", "Video generation failed.")
                                            }
                                        } catch (error: Exception) {
                                            videoStatus = error.message ?: "Could not check video status."
                                        } finally { videoLoading = false }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Check generation status") }
                        }
                        if (videoFileId.isNotBlank() || mergedVideoFile != null) {
                            Button(
                                enabled = !videoLoading,
                                onClick = { saveVideoPicker.launch("riksdo-video.mp4") },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Save MP4") }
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