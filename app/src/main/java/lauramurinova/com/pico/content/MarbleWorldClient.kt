package lauramurinova.com.pico.content

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val MARBLE_BASE_URL = "https://api.worldlabs.ai/marble/v1"
private const val POLL_INTERVAL_MS = 10_000L
private const val MAX_POLL_ATTEMPTS = 40 // ~6.5 minutes; generation is documented as taking ~5 minutes

/**
 * Generates a Marble world from [prompt] (optionally anchored to [referenceImage] as a style
 * reference) and returns the downloaded Gaussian-splat (.spz) file, saved under [outputDir].
 * Pass a durable directory (e.g. Context.filesDir) — this is a paid generation, not a cache.
 * Blocking (network I/O, sleeps between polls) — call from Dispatchers.IO.
 */
fun generateSafeSpaceSplat(
    prompt: String,
    apiKey: String,
    referenceImage: File?,
    outputDir: File,
): File {
    val referenceAssetId = referenceImage?.let { uploadReferenceImage(it, apiKey) }
    val operationId = startWorldGeneration(prompt, apiKey, referenceAssetId)
    val spzUrl = pollForSplatUrl(operationId, apiKey)
    val destination = File(outputDir, "safe-space-${System.currentTimeMillis()}.spz")
    downloadToFile(spzUrl, destination)
    return destination
}

private fun uploadReferenceImage(file: File, apiKey: String): String {
    val prepareBody = JSONObject().apply {
        put("file_name", file.name)
        put("kind", "image")
    }
    val prepareConnection =
        (URL("$MARBLE_BASE_URL/media-assets:prepare_upload").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("WLT-Api-Key", apiKey)
            connectTimeout = 15_000
            readTimeout = 30_000
        }
    prepareConnection.outputStream.use { it.write(prepareBody.toString().toByteArray()) }
    val prepareResponseBody = prepareConnection.readBody()
    check(prepareConnection.responseCode in 200..299) { "HTTP ${prepareConnection.responseCode}: $prepareResponseBody" }

    val prepareResponse = JSONObject(prepareResponseBody)
    val mediaAssetId = prepareResponse.getJSONObject("media_asset").getString("media_asset_id")
    val uploadInfo = prepareResponse.getJSONObject("upload_info")
    val uploadUrl = uploadInfo.getString("upload_url")
    val requiredHeaders = uploadInfo.optJSONObject("required_headers")

    val uploadConnection = (URL(uploadUrl).openConnection() as HttpURLConnection).apply {
        requestMethod = "PUT"
        doOutput = true
        connectTimeout = 15_000
        readTimeout = 30_000
    }
    requiredHeaders?.keys()?.forEach { key ->
        uploadConnection.setRequestProperty(key, requiredHeaders.getString(key))
    }
    uploadConnection.outputStream.use { output -> file.inputStream().use { it.copyTo(output) } }
    val uploadResponseBody = uploadConnection.readBody()
    check(uploadConnection.responseCode in 200..299) { "HTTP ${uploadConnection.responseCode} uploading reference image: $uploadResponseBody" }

    return mediaAssetId
}

private fun startWorldGeneration(prompt: String, apiKey: String, referenceAssetId: String?): String {
    val worldPrompt = if (referenceAssetId != null) {
        JSONObject().apply {
            put("type", "image")
            put(
                "image_prompt",
                JSONObject().apply {
                    put("source", "media_asset")
                    put("media_asset_id", referenceAssetId)
                },
            )
            put("text_prompt", prompt)
        }
    } else {
        JSONObject().apply {
            put("type", "text")
            put("text_prompt", prompt)
        }
    }

    val body = JSONObject().apply {
        put("display_name", "Safe Place")
        put("model", "marble-1.1")
        put("world_prompt", worldPrompt)
    }

    val connection = (URL("$MARBLE_BASE_URL/worlds:generate").openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        doOutput = true
        setRequestProperty("Content-Type", "application/json")
        setRequestProperty("WLT-Api-Key", apiKey)
        connectTimeout = 15_000
        readTimeout = 30_000
    }
    connection.outputStream.use { it.write(body.toString().toByteArray()) }

    val responseBody = connection.readBody()
    check(connection.responseCode in 200..299) { "HTTP ${connection.responseCode}: $responseBody" }
    return JSONObject(responseBody).getString("operation_id")
}

private fun pollForSplatUrl(operationId: String, apiKey: String): String {
    repeat(MAX_POLL_ATTEMPTS) {
        val connection = (URL("$MARBLE_BASE_URL/operations/$operationId").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("WLT-Api-Key", apiKey)
            connectTimeout = 15_000
            readTimeout = 30_000
        }
        val responseBody = connection.readBody()
        check(connection.responseCode in 200..299) { "HTTP ${connection.responseCode}: $responseBody" }

        val operation = JSONObject(responseBody)
        if (operation.optBoolean("done")) {
            val error = operation.optJSONObject("error")
            check(error == null) { "Marble generation failed: $error" }

            val spzUrls = operation.getJSONObject("response")
                .getJSONObject("assets")
                .optJSONObject("splats")
                ?.optJSONObject("spz_urls")
            checkNotNull(spzUrls) { "Marble response had no splat (spz_urls) output" }
            check(spzUrls.length() > 0) { "Marble response's spz_urls was empty" }

            // Prefer full resolution for visual quality/coverage when walking through the space;
            // fall back to a named lighter tier, then whichever entry is present.
            val preferredKey = spzUrls.keys().asSequence().firstOrNull { it.contains("full") }
                ?: spzUrls.keys().asSequence().firstOrNull { it.contains("500k") }
                ?: spzUrls.keys().asSequence().firstOrNull { it.contains("100k") }
                ?: spzUrls.keys().asSequence().first()
            return spzUrls.getString(preferredKey)
        }
        Thread.sleep(POLL_INTERVAL_MS)
    }
    error("Timed out waiting for Marble world generation")
}

private fun downloadToFile(url: String, destination: File) {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 15_000
        readTimeout = 60_000
    }
    check(connection.responseCode in 200..299) { "HTTP ${connection.responseCode} downloading splat" }
    connection.inputStream.use { input ->
        destination.outputStream().use { output -> input.copyTo(output) }
    }
}

private fun HttpURLConnection.readBody(): String =
    (if (responseCode in 200..299) inputStream else errorStream)
        ?.bufferedReader()
        ?.use { it.readText() }
        .orEmpty()
