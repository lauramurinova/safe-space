package lauramurinova.com.pico.content

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import lauramurinova.com.pico.BuildConfig
import lauramurinova.com.pico.R
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

@Composable
fun HomePage() {
    var transcript by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().padding(64.dp)) {
        Row(
            modifier = Modifier.fillMaxSize().weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {

            Text(
                modifier = Modifier.weight(1f),
                text = stringResource(R.string.hello),
                color = PicoTheme.colorScheme.labelPrimary,
                style = PicoTheme.typography.titleLarge.copy(
                    fontSize = 64.sp
                ),
                textAlign = TextAlign.Center
            )

            SpatialView(
                modifier = Modifier.size(360.dp),
                initial = { content, _ ->
                    val model = Entity.loadSuspend(uriString = "asset://box.usdz").apply { content
                        components[TransformComponent::class.java]?.apply {
                            setEulerAngles(EulerAngles(90f, 0f, 0f))
                            setPosition(Vector3(0f, 0f, -.2f))
                        }
                    }
                    content.addEntity(model)
                }
            )
        }

        VoiceToTextDemo(onTranscribed = { transcript = it })

        SavedSafeSpace()

        DogAdder()

        if (transcript.isNotBlank()) {
            SafeSpaceBuilder(prompt = transcript)
        }
    }

}

/**
 * Always-visible entry point into a previously generated safe place (if one exists on disk), so
 * relaunching the app never forces a fresh — paid — Marble generation just to look around again.
 */
@Composable
private fun SavedSafeSpace() {
    val context = LocalContext.current
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()

    val savedSplat = remember { SafeSpaceStorage.loadLastSplat(context) } ?: return

    Column(modifier = Modifier.padding(top = 32.dp)) {
        Text(
            text = "Saved safe place",
            color = PicoTheme.colorScheme.labelPrimary,
            style = PicoTheme.typography.titleLarge.copy(fontSize = 28.sp),
        )
        Button(
            onClick = {
                SafeSpaceState.splatFile.value = savedSplat
                SafeSpaceState.dogModelFile.value = SafeSpaceStorage.loadLastDogModel(context)
                scope.launch { navigator.openStage(id = SafeSpaceState.STAGE_ID, style = StageStyle.Full) }
            },
        ) {
            Text("Re-enter Your Safe Place")
        }
    }
}

private const val DOG_IMAGE_ASSET_PATH = "dog.jpg"

/**
 * Generates a 3D model of the user's dog from a bundled reference photo (assets/dog.jpg) via
 * Tripo's image-to-model API, and stores it for SafeSpaceStage to place in the scene. Must run
 * before entering the Stage — the dog is added when the Stage's SpatialView first initializes.
 */
@Composable
private fun DogAdder() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val apiKeyConfigured = remember { BuildConfig.TRIPO_API_KEY.isNotBlank() }
    val dogImage = remember { copyAssetToCache(context, DOG_IMAGE_ASSET_PATH) }
    var isBuilding by remember { mutableStateOf(false) }
    var isAdded by remember { mutableStateOf(SafeSpaceState.dogModelFile.value != null) }
    var statusText by remember {
        mutableStateOf(
            when {
                !apiKeyConfigured -> "Set tripo.apiKey in local.properties to enable this."
                dogImage == null -> "Add a photo at assets/dog.jpg to enable this."
                isAdded -> "Added — will appear next time you enter."
                else -> "Generates a 3D model of your dog from the photo and places it in the scene."
            }
        )
    }

    Column(modifier = Modifier.padding(top = 32.dp)) {
        Text(
            text = "Your dog",
            color = PicoTheme.colorScheme.labelPrimary,
            style = PicoTheme.typography.titleLarge.copy(fontSize = 28.sp),
        )
        Text(
            text = statusText,
            color = PicoTheme.colorScheme.labelSecondary,
            style = PicoTheme.typography.bodyLarge,
        )
        Button(
            onClick = {
                val image = dogImage ?: return@Button
                isBuilding = true
                statusText = "Generating your dog... this can take a few minutes."
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            generateTripoModel(
                                apiKey = BuildConfig.TRIPO_API_KEY,
                                outputDir = context.filesDir,
                                referenceImage = image,
                            )
                        }
                    }
                    isBuilding = false
                    result.onSuccess { file ->
                        SafeSpaceStorage.saveLastDogModel(context, file)
                        SafeSpaceState.dogModelFile.value = file
                        isAdded = true
                        statusText = "Added — will appear next time you enter."
                    }.onFailure { error ->
                        statusText = "Failed to generate your dog: ${error.message}"
                    }
                }
            },
            enabled = apiKeyConfigured && dogImage != null && !isBuilding && !isAdded,
        ) {
            Text(if (isBuilding) "Generating..." else "Add My Dog")
        }
    }
}

private fun copyAssetToCache(context: android.content.Context, assetPath: String): File? {
    return try {
        val outFile = File(context.cacheDir, assetPath)
        context.assets.open(assetPath).use { input ->
            outFile.outputStream().use { output -> input.copyTo(output) }
        }
        outFile
    } catch (_: java.io.FileNotFoundException) {
        null
    }
}

private enum class RecordingState { IDLE, RECORDING, TRANSCRIBING }

/**
 * Records mic audio locally, then uploads it to ElevenLabs' cloud Speech-to-Text API for
 * transcription. There is no on-device recognizer service on PICO (confirmed separately via
 * android.speech.SpeechRecognizer.isRecognitionAvailable returning false), so recognition has
 * to happen server-side.
 */
@Composable
private fun VoiceToTextDemo(onTranscribed: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasRecordAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val apiKeyConfigured = remember { BuildConfig.ELEVENLABS_API_KEY.isNotBlank() }
    var recordingState by remember { mutableStateOf(RecordingState.IDLE) }
    var transcript by remember { mutableStateOf("") }
    var statusText by remember {
        mutableStateOf(
            if (apiKeyConfigured) {
                "Tap to record, tap again to transcribe."
            } else {
                "Set elevenlabs.apiKey in local.properties to enable transcription."
            }
        )
    }

    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recordingFile by remember { mutableStateOf<File?>(null) }

    fun startRecording() {
        val file = File(context.cacheDir, "voice-${UUID.randomUUID()}.m4a")
        val newRecorder = MediaRecorder(context).apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        recorder = newRecorder
        recordingFile = file
        transcript = ""
        statusText = "Recording... tap to stop."
        recordingState = RecordingState.RECORDING
    }

    fun stopRecordingAndTranscribe() {
        val activeRecorder = recorder ?: return
        val file = recordingFile ?: return
        try {
            activeRecorder.stop()
        } finally {
            activeRecorder.release()
        }
        recorder = null
        recordingState = RecordingState.TRANSCRIBING
        statusText = "Transcribing..."

        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { uploadToElevenLabs(file, BuildConfig.ELEVENLABS_API_KEY) }
            }
            file.delete()
            result.onSuccess { text ->
                transcript = text
                statusText = if (text.isNotBlank()) "Transcribed." else "No speech detected."
                if (text.isNotBlank()) onTranscribed(text)
            }.onFailure { error ->
                statusText = "Transcription failed: ${error.message}"
            }
            recordingState = RecordingState.IDLE
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasRecordAudioPermission = granted
        if (granted) startRecording()
    }

    Column(modifier = Modifier.padding(top = 32.dp)) {
        Text(
            text = "Voice to text (ElevenLabs)",
            color = PicoTheme.colorScheme.labelPrimary,
            style = PicoTheme.typography.titleLarge.copy(fontSize = 28.sp),
        )
        Text(
            text = statusText,
            color = PicoTheme.colorScheme.labelSecondary,
            style = PicoTheme.typography.bodyLarge,
        )
        Button(
            onClick = {
                when {
                    !hasRecordAudioPermission -> permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    recordingState == RecordingState.IDLE -> startRecording()
                    recordingState == RecordingState.RECORDING -> stopRecordingAndTranscribe()
                }
            },
            enabled = apiKeyConfigured && recordingState != RecordingState.TRANSCRIBING,
        ) {
            Text(
                when (recordingState) {
                    RecordingState.IDLE -> "Start Recording"
                    RecordingState.RECORDING -> "Stop && Transcribe"
                    RecordingState.TRANSCRIBING -> "Transcribing..."
                }
            )
        }
        if (transcript.isNotEmpty()) {
            Text(
                text = "\"$transcript\"",
                color = PicoTheme.colorScheme.labelPrimary,
                style = PicoTheme.typography.titleLarge.copy(fontSize = 24.sp),
            )
        }
    }
}

/** Uploads [file] to ElevenLabs speech-to-text and returns the transcribed text. Blocking; call from Dispatchers.IO. */
private fun uploadToElevenLabs(file: File, apiKey: String): String {
    val boundary = "----PicoVoiceBoundary${UUID.randomUUID()}"
    val url = URL("https://api.elevenlabs.io/v1/speech-to-text")
    val connection = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        doOutput = true
        setRequestProperty("xi-api-key", apiKey)
        setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        connectTimeout = 15_000
        readTimeout = 30_000
    }

    connection.outputStream.use { output ->
        fun writeField(name: String, value: String) {
            output.write("--$boundary\r\n".toByteArray())
            output.write("Content-Disposition: form-data; name=\"$name\"\r\n\r\n".toByteArray())
            output.write("$value\r\n".toByteArray())
        }

        writeField("model_id", "scribe_v2")

        output.write("--$boundary\r\n".toByteArray())
        output.write(
            "Content-Disposition: form-data; name=\"file\"; filename=\"${file.name}\"\r\n".toByteArray()
        )
        output.write("Content-Type: audio/mp4\r\n\r\n".toByteArray())
        file.inputStream().use { it.copyTo(output) }
        output.write("\r\n".toByteArray())

        output.write("--$boundary--\r\n".toByteArray())
    }

    val responseCode = connection.responseCode
    val body = (if (responseCode in 200..299) connection.inputStream else connection.errorStream)
        ?.bufferedReader()
        ?.use { it.readText() }
        .orEmpty()

    if (responseCode !in 200..299) {
        error("HTTP $responseCode: $body")
    }

    return JSONObject(body).optString("text")
}

private const val REFERENCE_IMAGE_ASSET_PATH = "reference_room.jpg"

/**
 * Sends [prompt] to World Labs' Marble API to generate a 3D world (anchored to a bundled
 * reference-style image at assets/reference_room.jpg when present), downloads the resulting
 * Gaussian-splat (.spz) file, then opens the Stage fully immersive to render it (see
 * SafeSpaceStage).
 */
@Composable
private fun SafeSpaceBuilder(prompt: String) {
    val context = LocalContext.current
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()

    val apiKeyConfigured = remember { BuildConfig.WORLDLABS_API_KEY.isNotBlank() }
    var isBuilding by remember { mutableStateOf(false) }
    var statusText by remember {
        mutableStateOf(
            if (apiKeyConfigured) {
                "Uses the description above to build an immersive space around you."
            } else {
                "Set worldlabs.apiKey in local.properties to enable this."
            }
        )
    }

    Column(modifier = Modifier.padding(top = 32.dp)) {
        Text(
            text = "Your safe place",
            color = PicoTheme.colorScheme.labelPrimary,
            style = PicoTheme.typography.titleLarge.copy(fontSize = 28.sp),
        )
        Text(
            text = statusText,
            color = PicoTheme.colorScheme.labelSecondary,
            style = PicoTheme.typography.bodyLarge,
        )
        Button(
            onClick = {
                isBuilding = true
                statusText = "Building your safe place... this can take a few minutes."
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val referenceImage = copyAssetToCache(context, REFERENCE_IMAGE_ASSET_PATH)
                            generateSafeSpaceSplat(
                                prompt = prompt,
                                apiKey = BuildConfig.WORLDLABS_API_KEY,
                                referenceImage = referenceImage,
                                outputDir = context.filesDir,
                            )
                        }
                    }
                    isBuilding = false
                    result.onSuccess { file ->
                        SafeSpaceStorage.saveLastSplat(context, file)
                        statusText = "Ready."
                        SafeSpaceState.splatFile.value = file
                        navigator.openStage(id = SafeSpaceState.STAGE_ID, style = StageStyle.Full)
                    }.onFailure { error ->
                        statusText = "Failed to build safe place: ${error.message}"
                    }
                }
            },
            enabled = apiKeyConfigured && !isBuilding,
        ) {
            Text(if (isBuilding) "Building..." else "Build a New Safe Place")
        }
    }
}

