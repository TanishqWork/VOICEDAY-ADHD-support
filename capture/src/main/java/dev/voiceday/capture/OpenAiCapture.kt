package dev.voiceday.capture

import android.content.Context
import java.io.IOException
import java.net.URL
import java.time.ZonedDateTime
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

class OpenAiCapture(context: Context) {
    private val app = context.applicationContext
    private val instructions by lazy { raw(R.raw.capture_instructions) }
    private val schema by lazy { JSONObject(raw(R.raw.capture_schema)) }

    suspend fun understand(transcript: String, answers: List<Clarification>): CaptureUnderstanding =
        withContext(Dispatchers.IO) {
            val key = app.noBackupFilesDir.resolve("openai_api_key")
                .takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@withContext message("OpenAI access hasn’t been set up on this device.")
            val now = ZonedDateTime.now().withNano(0)
            val clarification = JSONArray()
            answers.forEach { (question, answer) ->
                clarification.put(JSONObject().put("question", question).put("answer", answer))
            }
            val input = JSONObject().put("transcript", transcript).put("local_time", now.toOffsetDateTime().toString())
                .put("time_zone", now.zone.id).put("clarifications", clarification)
            val format = JSONObject().put("type", "json_schema").put("name", "voiceday_capture")
                .put("strict", true).put("schema", schema)
            val payload = JSONObject().put("model", "gpt-5-mini").put("store", false)
                .put("max_output_tokens", 2500).put("reasoning", JSONObject().put("effort", "minimal"))
                .put("instructions", instructions).put("input", input.toString())
                .put("text", JSONObject().put("format", format))
            val connection = URL("https://api.openai.com/v1/responses").openConnection() as HttpsURLConnection
            try {
                connection.requestMethod = "POST"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 8_000
                connection.readTimeout = 18_000
                connection.doOutput = true
                connection.setRequestProperty("Authorization", "Bearer $key")
                connection.setRequestProperty("Content-Type", "application/json")
                val body = payload.toString().toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
                when (connection.responseCode) {
                    200 -> connection.inputStream.bufferedReader().use { interpret(JSONObject(it.readText()), now) }
                    401, 403 -> message("OpenAI couldn’t authorize this device. Check its API access.")
                    429 -> message("OpenAI is busy or has reached your usage limit. Try again later.")
                    else -> message("OpenAI couldn’t process the request. Your draft is still here.")
                }
            } catch (_: IOException) {
                message("Couldn’t reach OpenAI. Check your connection and try again.")
            } catch (_: JSONException) {
                message("OpenAI returned an unreadable response. Try again.")
            } finally {
                connection.disconnect()
            }
        }

    private fun interpret(response: JSONObject, now: ZonedDateTime): CaptureUnderstanding {
        if (response.optString("status") != "completed") return message("OpenAI didn’t finish the request. Try again.")
        val output = response.getJSONArray("output")
        val text = StringBuilder()
        for (i in 0 until output.length()) {
            val item = output.getJSONObject(i)
            if (item.optString("type") != "message") continue
            val content = item.getJSONArray("content")
            for (j in 0 until content.length()) {
                val part = content.getJSONObject(j)
                when (part.getString("type")) {
                    "refusal" -> return message("OpenAI couldn’t help with that request.")
                    "output_text" -> text.append(part.getString("text"))
                }
            }
        }
        return decodeCapturePlan(JSONObject(text.toString()), now)
    }

    private fun raw(id: Int) = app.resources.openRawResource(id).bufferedReader().use { it.readText() }
    private fun message(text: String) = CaptureUnderstanding.Message(text)
}
