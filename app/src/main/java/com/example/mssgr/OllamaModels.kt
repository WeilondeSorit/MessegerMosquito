package com.example.mssgr

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/** A locally stored character conversation. No data is sent to the messenger backend. */
data class LocalAiChat(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val model: String,
    val systemPrompt: String = "",
    val userDescriptionId: String? = null,
    val think: Boolean = false,
    val temperature: Double = 0.8,
    val contextLength: Int = 8192,
    val messages: List<LocalAiMessage> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long = 0L,
    val readPosition: Int = -1
)

data class LocalAiMessage(
    val role: String,
    val content: String,
    val timestamp: Long = System.currentTimeMillis()
)

class LocalAiStore(context: Context, private val suffix: String) {
    private val prefs = context.getSharedPreferences("local_ai_chats$suffix", Context.MODE_PRIVATE)

    suspend fun readSnapshot() = withContext(writerDispatcher) {
        load() to loadDescriptions()
    }

    private fun load(): List<LocalAiChat> {
        val encrypted = prefs.getString("encrypted_chats", null)
        val json = if (encrypted != null) TranscriptCipher.decrypt(encrypted, "chats$suffix")
            else prefs.getString("chats", null) ?: return emptyList()
        val array = JSONArray(json)
        val chats = (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val messages = item.optJSONArray("messages") ?: JSONArray()
            val id = item.optString("id").ifBlank { UUID.randomUUID().toString() }
            LocalAiChat(
                id = id,
                title = item.optString("title", "Персонаж"),
                model = item.optString("model"),
                systemPrompt = item.optString("systemPrompt"),
                userDescriptionId = item.optString("userDescriptionId").ifBlank { null },
                think = item.optBoolean("think", false),
                temperature = item.optDouble("temperature", 0.8),
                contextLength = item.optInt("contextLength", 8192),
                messages = (0 until messages.length()).map { messageIndex ->
                    val message = messages.getJSONObject(messageIndex)
                    LocalAiMessage(
                        role = message.optString("role"),
                        content = message.optString("content"),
                        timestamp = message.optLong("timestamp", System.currentTimeMillis())
                    )
                },
                updatedAt = item.optLong("updatedAt", System.currentTimeMillis()),
                lastOpenedAt = item.optLong("lastOpenedAt", 0L),
                readPosition = positions.getInt(id, item.optInt("readPosition", -1)).coerceAtLeast(-1)
            )
        }.sortedByDescending { it.updatedAt }
        if (encrypted == null) save(chats)
        return chats
    }

    private val positions = context.getSharedPreferences("ai_positions$suffix", Context.MODE_PRIVATE)

    fun savePosition(id: String, position: Int) {
        positions.edit().putInt(id, position).apply()
    }

    // Serialize immutable snapshots in order, even when leaving the activity.
    companion object {
        private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()
        private val writerDispatcher = writer.asCoroutineDispatcher()
    }

    fun save(chats: List<LocalAiChat>) = writer.execute {
        val array = JSONArray()
        chats.forEach { chat ->
            val messages = JSONArray()
            chat.messages.forEach { message ->
                messages.put(
                    JSONObject()
                        .put("role", message.role)
                        .put("content", message.content)
                        .put("timestamp", message.timestamp)
                )
            }
            array.put(
                JSONObject()
                    .put("id", chat.id)
                    .put("title", chat.title)
                    .put("model", chat.model)
                    .put("systemPrompt", chat.systemPrompt)
                    .put("userDescriptionId", chat.userDescriptionId)
                    .put("think", chat.think)
                    .put("temperature", chat.temperature)
                    .put("contextLength", chat.contextLength)
                    .put("messages", messages)
                    .put("updatedAt", chat.updatedAt)
                    .put("lastOpenedAt", chat.lastOpenedAt)
                    .put("readPosition", chat.readPosition)
            )
        }
        prefs.edit()
            .putString("encrypted_chats", TranscriptCipher.encrypt(array.toString(), "chats$suffix"))
            .remove("chats").apply()
    }

    fun loadDescriptions(): List<UserDescription> {
        val raw = prefs.getString("descriptions", null) ?: return emptyList()
        val array = JSONArray(TranscriptCipher.decrypt(raw, "descriptions$suffix"))
        return List(array.length()) { index ->
            val item = array.getJSONObject(index)
            UserDescription(item.getString("name"), item.getString("text"), item.getString("id"))
        }
    }

    fun saveDescriptions(profiles: List<UserDescription>) = writer.execute {
        val array = JSONArray()
        profiles.forEach {
            array.put(JSONObject().put("id", it.id).put("name", it.name).put("text", it.text))
        }
        val value = TranscriptCipher.encrypt(array.toString(), "descriptions$suffix")
        prefs.edit().putString("descriptions", value).apply()
    }

    fun baseUrl(): String = prefs.getString(
        "baseUrl",
        "http://192.168.1.100:11434"
    ) ?: "http://192.168.1.100:11434"

    fun setBaseUrl(value: String) {
        prefs.edit().putString("baseUrl", value.trim().trimEnd('/')).apply()
    }
}

internal fun isValidEndpoint(url: String, allowHttp: Boolean): Boolean = runCatching {
    val endpoint = java.net.URI(url.trim())
    (endpoint.scheme == "https" || (allowHttp && endpoint.scheme == "http")) &&
        endpoint.host != null && endpoint.rawUserInfo == null &&
        endpoint.rawQuery == null && endpoint.rawFragment == null &&
        (endpoint.port == -1 || endpoint.port in 1..65535)
}.getOrDefault(false)

class OllamaClient {
    private val client = OkHttpClient.Builder()
        .followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .build()

    suspend fun models(baseUrl: String): List<String> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/api/tags")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Ollama HTTP ${response.code}")
            val body = response.body?.string().orEmpty()
            val models = JSONObject(body).optJSONArray("models") ?: JSONArray()
            (0 until models.length())
                .map { models.getJSONObject(it).optString("name") }
                .filter { it.isNotBlank() }
        }
    }

    /**
     * Streams assistant text as Ollama emits NDJSON chunks. The flow is cancelled
     * by cancelling the underlying OkHttp call, so leaving the chat does not leave
     * a request running indefinitely. Only message.content is emitted; reasoning
     * tokens in message.thinking are intentionally not shown as chat text.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun chatStream(
        baseUrl: String,
        chat: LocalAiChat,
        history: List<LocalAiMessage>,
        userText: String,
        systemPrompt: String = chat.systemPrompt
    ): Flow<String> = callbackFlow {
        val messages = JSONArray()
        if (systemPrompt.isNotBlank()) {
            messages.put(
                JSONObject()
                    .put("role", "system")
                    .put("content", systemPrompt)
            )
        }
        history.forEach { message ->
            messages.put(
                JSONObject()
                    .put("role", message.role)
                    .put("content", message.content)
            )
        }
        messages.put(JSONObject().put("role", "user").put("content", userText))

        val payload = JSONObject()
            .put("model", chat.model)
            .put("messages", messages)
            .put("stream", true)
            .put("think", chat.think)
            .put(
                "options",
                JSONObject()
                    .put("temperature", chat.temperature)
                    .put("num_ctx", chat.contextLength)
            )

        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/api/chat")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val call = client.newCall(request)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, exception: java.io.IOException) {
                close(exception)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { httpResponse ->
                    if (!httpResponse.isSuccessful) {
                        val errorBody = httpResponse.body?.string().orEmpty()
                        close(IllegalStateException("Ollama HTTP ${httpResponse.code}: $errorBody"))
                        return
                    }

                    val body = httpResponse.body
                    if (body == null) {
                        close(IllegalStateException("Ollama вернул пустой ответ"))
                        return
                    }

                    try {
                        val source = body.source()
                        while (!source.exhausted()) {
                            val line = source.readUtf8Line() ?: break
                            if (line.isBlank()) continue

                            val chunk = runCatching { JSONObject(line) }.getOrNull() ?: continue
                            val content = chunk.optJSONObject("message")
                                ?.optString("content")
                                .orEmpty()

                            if (content.isNotEmpty()) {
                                // Slow consumers should pause this OkHttp worker, not truncate a reply.
                                val result = trySendBlocking(content)
                                if (result.isFailure) {
                                    call.cancel()
                                    break
                                }
                            }

                            if (chunk.optBoolean("done")) break
                        }
                        close()
                    } catch (exception: Exception) {
                        close(exception)
                    }
                }
            }
        })

        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)

}
