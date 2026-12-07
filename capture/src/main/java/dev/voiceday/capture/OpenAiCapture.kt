package dev.voiceday.capture

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

class OpenAiCapture(private val endpoint: String, private val relayToken: String) {
    suspend fun understand(transcript: String, answers: List<Clarification>): CaptureUnderstanding =
        withContext(Dispatchers.IO) {
            if (endpoint.isBlank()) return@withContext message("This build needs a VoiceDay capture server address.")
            val now = ZonedDateTime.now().withNano(0)
            val clarification = JSONArray()
            answers.forEach { (question, answer) ->
                clarification.put(JSONObject().put("question", question).put("answer", answer))
            }
            val payload = JSONObject().put("transcript", transcript).put("local_time", now.toOffsetDateTime().toString())
                .put("time_zone", now.zone.id).put("clarifications", clarification)
            val connection = URL(endpoint).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 8_000
                connection.readTimeout = 35_000
                connection.doOutput = true
                if (relayToken.isNotEmpty()) connection.setRequestProperty("Authorization", "Bearer $relayToken")
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val body = payload.toString().toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
                when (connection.responseCode) {
                    200 -> connection.inputStream.bufferedReader().use { decodeCapturePlan(JSONObject(it.readText()), now) }
                    401, 403 -> message("This build couldn’t access the VoiceDay capture server.")
                    422 -> message("This request is too long or incomplete. Edit it and try again.")
                    429 -> message("VoiceDay has reached its request limit. Try again later.")
                    else -> message("VoiceDay couldn’t process the request. Your draft is still here.")
                }
            } catch (_: IOException) {
                message("Couldn’t reach the VoiceDay capture server. Your draft is still here.")
            } catch (_: JSONException) {
                message("VoiceDay received an unreadable response. Try again.")
            } finally {
                connection.disconnect()
            }
        }

    private fun message(text: String) = CaptureUnderstanding.Message(text)
}
