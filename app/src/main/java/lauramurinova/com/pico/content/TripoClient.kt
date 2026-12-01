package lauramurinova.com.pico.content

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

private const val TRIPO_BASE_URL = "https://api.tripo3d.ai/v2/openapi"
private const val POLL_INTERVAL_MS = 2_000L
private const val MAX_POLL_ATTEMPTS = 150 // ~5 minutes

/**
 * Generates a 3D model from [referenceImage] (preferred, image_to_model) or [prompt]
 * (text_to_model) via Tripo3D, and returns the downloaded textured GLB file under [outputDir].
 * Blocking (network I/O, sleeps between polls) — call from Dispatchers.IO.
 */
fun generateTripoModel(
    apiKey: String,
    outputDir: File,
    referenceImage: File? = null,
    prompt: String? = null,
): File {
    require(referenceImage != null || !prompt.isNullOrBlank()) {
        "Provide either a reference image or a prompt"
    }

    val taskId = if (referenceImage != null) {
        val imageToken = uploadImage(referenceImage, apiKey)
        startImageToModelTask(imageToken, apiKey)
    } else {
        startTextToModelTask(prompt!!, apiKey)
    }

    val modelUrl = pollForModelUrl(taskId, apiKey)
    val destination = File(outputDir, "tripo-${UUID.randomUUID()}.glb")
    downloadToFile(modelUrl, destination)
    return destination
}

private fun uploadImage(file: File, apiKey: String): String {
    // Decode + re-encode: keeps only pixel data, dropping EXIF (e.g. GPS location) before it
    // ever leaves the device.
    val bitmap = BitmapFactory.decodeFile(file.absolutePath)
        ?: error("Could not decode image: ${file.absolutePath}")
    val strippedBytes = ByteArrayOutputStream().use { buffer ->
        bitmap.compress(Bitmap.CompressFormat.JPEG, 92, buffer)
        buffer.toByteArray()
    }
    bitmap.recycle()

    val boundary = "----TripoUploadBoundary${UUID.randomUUID()}"
    val connection = (URL("$TRIPO_BASE_URL/upload/sts").openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        doOutput = true
        setRequestProperty("Authorization", "Bearer $apiKey")
        setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        connectTimeout = 15_000
        readTimeout = 30_000
    }

    connection.outputStream.use { output ->
        output.write("--$boundary\r\n".toByteArray())
        output.write(
            "Content-Disposition: form-data; name=\"file\"; filename=\"${file.name}\"\r\n".toByteArray()
        )
        output.write("Content-Type: image/jpeg\r\n\r\n".toByteArray())
        output.write(strippedBytes)
        output.write("\r\n--$boundary--\r\n".toByteArray())
    }

    val responseBody = connection.readBody()
    check(connection.responseCode in 200..299) { "HTTP ${connection.responseCode}: $responseBody" }
    return JSONObject(responseBody).getJSONObject("data").getString("image_token")
}

private fun startImageToModelTask(imageToken: String, apiKey: String): String {
    val body = JSONObject().apply {
        put("type", "image_to_model")
        put(
            "file",
            JSONObject().apply {
                put("type", "jpg")
                put("file_token", imageToken)
            },
        )
        put("auto_size", true) // scale the model to real-world (meter) dimensions
    }
    return submitTask(body, apiKey)
}

private fun startTextToModelTask(prompt: String, apiKey: String): String {
    val body = JSONObject().apply {
        put("type", "text_to_model")
        put("prompt", prompt)
    }
    return submitTask(body, apiKey)
}

private fun submitTask(body: JSONObject, apiKey: String): String {
    val connection = (URL("$TRIPO_BASE_URL/task").openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        doOutput = true
        setRequestProperty("Authorization", "Bearer $apiKey")
        setRequestProperty("Content-Type", "application/json")
        connectTimeout = 15_000
        readTimeout = 30_000
    }
    connection.outputStream.use { it.write(body.toString().toByteArray()) }

    val responseBody = connection.readBody()
    check(connection.responseCode in 200..299) { "HTTP ${connection.responseCode}: $responseBody" }
    return JSONObject(responseBody).getJSONObject("data").getString("task_id")
}

private fun pollForModelUrl(taskId: String, apiKey: String): String {
    repeat(MAX_POLL_ATTEMPTS) {
        val connection = (URL("$TRIPO_BASE_URL/task/$taskId").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $apiKey")
            connectTimeout = 15_000
            readTimeout = 30_000
        }
        val responseBody = connection.readBody()
        check(connection.responseCode in 200..299) { "HTTP ${connection.responseCode}: $responseBody" }

        val data = JSONObject(responseBody).getJSONObject("data")
        when (data.getString("status")) {
            "success" -> {
                val output = data.getJSONObject("output")
                return output.optString("pbr_model").ifBlank {
                    output.optString("model").ifBlank {
                        output.optString("base_model").ifBlank {
                            error("Tripo task succeeded but returned no model URL")
                        }
                    }
                }
            }
            "failed", "banned", "expired", "cancelled", "unknown" -> {
                error("Tripo task ended with status: ${data.getString("status")}")
            }
            // else: queued/running — keep polling
        }
        Thread.sleep(POLL_INTERVAL_MS)
    }
    error("Timed out waiting for Tripo model generation")
}

private fun downloadToFile(url: String, destination: File) {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 15_000
        readTimeout = 60_000
    }
    check(connection.responseCode in 200..299) { "HTTP ${connection.responseCode} downloading model" }
    connection.inputStream.use { input ->
        destination.outputStream().use { output -> input.copyTo(output) }
    }
}

private fun HttpURLConnection.readBody(): String =
    (if (responseCode in 200..299) inputStream else errorStream)
        ?.bufferedReader()
        ?.use { it.readText() }
        .orEmpty()
