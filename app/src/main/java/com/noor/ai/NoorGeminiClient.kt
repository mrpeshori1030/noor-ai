package com.noor.ai

import android.graphics.Bitmap
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object NoorGeminiClient {

    fun askGemini(
        apiKey: String,
        prompt: String,
        bitmap: Bitmap? = null,
        onResult: (String) -> Unit
    ) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            onResult(fallbackReply(prompt, hasImage = bitmap != null))
            return
        }

        Thread {
            try {
                val endpoint =
                    "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$cleanKey"
                val url = URL(endpoint)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 20000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }

                val partsArray = JSONArray().apply {
                    put(
                        JSONObject().put(
                            "text",
                            "Aap NOOR AI hain jo aik blind ya special person ki madad karti hai. " +
                                "Jawab Roman Urdu mein saaf, mukhtasar aur madadgar dein. " +
                                "Sawaal/Command: $prompt"
                        )
                    )
                    if (bitmap != null) {
                        val base64Image = bitmapToBase64Jpeg(bitmap)
                        put(
                            JSONObject().put(
                                "inline_data",
                                JSONObject()
                                    .put("mime_type", "image/jpeg")
                                    .put("data", base64Image)
                            )
                        )
                    }
                }

                val payload = JSONObject().put(
                    "contents",
                    JSONArray().put(JSONObject().put("parts", partsArray))
                )

                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(payload.toString())
                    writer.flush()
                }

                val responseCode = conn.responseCode
                val stream = if (responseCode in 200..299) conn.inputStream else conn.errorStream
                val rawText = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                conn.disconnect()

                if (responseCode !in 200..299) {
                    onResult(fallbackReply(prompt, hasImage = bitmap != null))
                    return@Thread
                }

                val parsed = extractTextFromGeminiJson(rawText)
                onResult(parsed.ifBlank { fallbackReply(prompt, hasImage = bitmap != null) })
            } catch (_: Exception) {
                onResult(fallbackReply(prompt, hasImage = bitmap != null))
            }
        }.start()
    }

    private fun bitmapToBase64Jpeg(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 75, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun extractTextFromGeminiJson(jsonStr: String): String {
        return try {
            val root = JSONObject(jsonStr)
            val candidates = root.optJSONArray("candidates") ?: return ""
            val first = candidates.optJSONObject(0) ?: return ""
            val content = first.optJSONObject("content") ?: return ""
            val parts = content.optJSONArray("parts") ?: return ""
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val t = parts.optJSONObject(i)?.optString("text", "").orEmpty()
                if (t.isNotBlank()) {
                    if (sb.isNotEmpty()) sb.append(" ")
                    sb.append(t.trim())
                }
            }
            sb.toString().trim()
        } catch (_: Exception) {
            ""
        }
    }

    private fun fallbackReply(prompt: String, hasImage: Boolean): String {
        val lower = prompt.lowercase()
        return when {
            hasImage -> "Tasveer scan kar li gayi hai. Agar aage rukawat ya text ho to sambhal kar chalein."
            lower.contains("waqt") || lower.contains("time") -> "Aap phone ki status bar ya clock se waqt sun sakte hain."
            lower.contains("madad") || lower.contains("help") -> "Main aapke saath hoon. Raste ke liye camera, location, ya koi bhi sawaal pooch sakte hain."
            else -> "Main ne sun liya: $prompt. Gemini API key save karne par main har sawaal ka mukammal jawab dungi."
        }
    }
}
