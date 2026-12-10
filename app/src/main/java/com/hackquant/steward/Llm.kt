package com.hackquant.steward

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object Llm {
    private const val TAG = "StewardLlm"
    private const val PREFS = "steward_llm"
    val status = MutableStateFlow("Not configured")
    val lastError = MutableStateFlow<String?>(null)

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    enum class Provider(
        val id: String,
        val label: String,
        val baseUrl: String,
        val defaultModel: String,
        val sampleModels: List<String>,
        val keyHint: String,
    ) {
        OPENROUTER(
            id = "openrouter",
            label = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            defaultModel = "openai/gpt-oss-20b:free",
            sampleModels = listOf(
                "openai/gpt-oss-20b:free",
                "google/gemini-2.5-flash",
                "anthropic/claude-3.5-haiku",
                "meta-llama/llama-3.3-70b-instruct:free",
            ),
            keyHint = "sk-or-v1-...",
        ),
        OPENAI(
            id = "openai",
            label = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            defaultModel = "gpt-4o-mini",
            sampleModels = listOf("gpt-4o-mini", "gpt-4.1-mini", "gpt-4.1-nano"),
            keyHint = "sk-...",
        ),
        GEMINI(
            id = "gemini",
            label = "Google AI Studio",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            defaultModel = "gemini-2.5-flash",
            sampleModels = listOf("gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.5-pro"),
            keyHint = "AIza...",
        ),
        GROQ(
            id = "groq",
            label = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            defaultModel = "llama-3.3-70b-versatile",
            sampleModels = listOf("llama-3.3-70b-versatile", "llama-3.1-8b-instant"),
            keyHint = "gsk_...",
        ),
        FREEAI(
            id = "freeai",
            label = "FreeAI",
            baseUrl = "https://www.freeai.com/api/v1",
            defaultModel = "freeai/llama-3.1-8b",
            sampleModels = listOf("freeai/llama-3.1-8b"),
            keyHint = "sk-or-...",
        ),
        CUSTOM(
            id = "custom",
            label = "Custom",
            baseUrl = "",
            defaultModel = "",
            sampleModels = emptyList(),
            keyHint = "API key (optional for local http://)",
        );

        companion object {
            fun detect(baseUrl: String): Provider {
                val u = normalizeBaseUrl(baseUrl).lowercase()
                return when {
                    u.contains("openrouter.ai") -> OPENROUTER
                    u.contains("api.openai.com") -> OPENAI
                    u.contains("generativelanguage.googleapis.com") -> GEMINI
                    u.contains("api.groq.com") -> GROQ
                    u.contains("www.freeai.com") -> FREEAI
                    else -> CUSTOM
                }
            }
        }
    }

    data class Config(val baseUrl: String, val apiKey: String, val model: String) {
        val provider: Provider get() = Provider.detect(baseUrl)
        val isReady: Boolean
            get() = baseUrl.isNotBlank() && model.isNotBlank() &&
                (apiKey.isNotBlank() || baseUrl.startsWith("http://", ignoreCase = true))
    }

    data class TestResult(val ok: Boolean, val message: String, val latencyMs: Long = 0)

    @Volatile var modelName = Provider.OPENROUTER.defaultModel
        private set

    @Volatile private var appCtx: Context? = null

    fun init(ctx: Context) {
        if (appCtx == null) appCtx = ctx.applicationContext
    }

    fun ready(ctx: Context? = null): Boolean {
        if (ctx != null) init(ctx)
        return config(ctx ?: appCtx)?.isReady == true
    }

    fun providerLabel(ctx: Context? = null): String =
        config(ctx ?: appCtx)?.provider?.label ?: "Cloud"

    fun config(ctx: Context?): Config? {
        val c = ctx ?: appCtx ?: return null
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val base = normalizeBaseUrl(p.getString("base_url", Provider.OPENROUTER.baseUrl) ?: Provider.OPENROUTER.baseUrl)
        val key = (p.getString("api_key", "") ?: "").trim()
        val model = (p.getString("model", Provider.OPENROUTER.defaultModel) ?: Provider.OPENROUTER.defaultModel).trim()
        return Config(base, key, model)
    }

    fun saveConfig(ctx: Context, baseUrl: String, apiKey: String, model: String) {
        init(ctx)
        val cleanBase = normalizeBaseUrl(baseUrl)
        val cleanKey = apiKey.trim()
        val cleanModel = model.trim()
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("base_url", cleanBase)
            .putString("api_key", cleanKey)
            .putString("model", cleanModel)
            .apply()
        lastError.value = null
        refreshStatus(Config(cleanBase, cleanKey, cleanModel))
    }

    fun load(ctx: Context) {
        init(ctx)
        refreshStatus(config(ctx))
    }

    private fun refreshStatus(cfg: Config?) {
        if (cfg == null) {
            status.value = "Not configured"
            return
        }
        modelName = cfg.model.ifBlank { "cloud" }
        status.value = when {
            cfg.baseUrl.isBlank() -> "No endpoint URL set"
            cfg.model.isBlank() -> "No model set"
            !cfg.isReady -> "No API key set"
            else -> "${cfg.provider.label} · ${cfg.model}"
        }
    }

    fun normalizeBaseUrl(raw: String): String {
        var u = raw.trim().trimEnd('/')
        if (u.isEmpty()) return ""
        if (!u.startsWith("http://", ignoreCase = true) && !u.startsWith("https://", ignoreCase = true)) {
            u = "https://$u"
        }
        if (u.endsWith("/chat/completions", ignoreCase = true)) {
            u = u.dropLast("/chat/completions".length).trimEnd('/')
        }
        return u
    }

    fun endpointUrl(baseUrl: String): String {
        val base = normalizeBaseUrl(baseUrl)
        require(base.isNotBlank()) { "Endpoint URL is empty" }
        return "$base/chat/completions"
    }

    fun extractContent(responseBody: String): String {
        val json = JSONObject(responseBody)
        val choices = json.optJSONArray("choices")
        if (choices == null || choices.length() == 0) error("No choices in response")
        val first = choices.getJSONObject(0)
        val msg = first.optJSONObject("message")
        val contentObj = msg?.opt("content")
        val text = when (contentObj) {
            is String -> contentObj
            is JSONArray -> buildString {
                for (i in 0 until contentObj.length()) {
                    val part = contentObj.optJSONObject(i)
                    append(part?.optString("text").orEmpty())
                }
            }
            else -> ""
        }.trim()
        if (text.isNotEmpty()) return text
        val fallback = first.optString("text").trim().ifEmpty { msg?.optString("reasoning")?.trim().orEmpty() }
        if (fallback.isNotEmpty()) return fallback
        error("Empty response from model")
    }

    fun parseError(code: Int, body: String?): String {
        if (body.isNullOrBlank()) return "HTTP $code"
        val extracted = runCatching {
            val j = JSONObject(body)
            j.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: j.optString("message").takeIf { it.isNotBlank() }
                ?: j.optString("detail").takeIf { it.isNotBlank() }
        }.getOrNull()
        val detail = (extracted ?: body).replace('\n', ' ').trim().take(160)
        return "HTTP $code: $detail"
    }

    private fun chat(cfg: Config, messages: JSONArray): String {
        if (cfg.baseUrl.isBlank()) error("No endpoint URL configured")
        if (cfg.model.isBlank()) error("No model configured")
        if (!cfg.isReady) error("No API key configured")

        val body = JSONObject()
            .put("model", cfg.model)
            .put("messages", messages)
            .toString()

        val url = endpointUrl(cfg.baseUrl)
        val reqBuilder = Request.Builder()
            .url(url)
            .addHeader("Content-Type", "application/json")
            .post(body.toRequestBody("application/json".toMediaType()))
        if (cfg.apiKey.isNotBlank()) {
            reqBuilder.addHeader("Authorization", "Bearer ${cfg.apiKey}")
        }
        if (cfg.provider == Provider.OPENROUTER) {
            reqBuilder.addHeader("HTTP-Referer", "https://github.com/hackquant/alfred")
            reqBuilder.addHeader("X-Title", "K.bot")
        }

        return try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val respBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error(parseError(resp.code, respBody))
                val out = extractContent(respBody)
                lastError.value = null
                out
            }
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            lastError.value = msg
            Log.w(TAG, "Cloud request failed ($url, model=${cfg.model}): $msg")
            throw e
        }
    }

    fun testConnection(baseUrl: String, apiKey: String, model: String): TestResult {
        val cfg = Config(normalizeBaseUrl(baseUrl), apiKey.trim(), model.trim())
        if (cfg.baseUrl.isBlank()) return TestResult(false, "Enter an endpoint Base URL first")
        if (cfg.model.isBlank()) return TestResult(false, "Enter a model ID first")
        if (!cfg.isReady) return TestResult(false, "Enter an API key first")

        val msgs = JSONArray()
            .put(JSONObject().put("role", "system").put("content", "Reply with OK."))
            .put(JSONObject().put("role", "user").put("content", "Ping"))
        val t0 = System.currentTimeMillis()
        return try {
            val reply = chat(cfg, msgs).replace('\n', ' ').trim().take(40)
            val ms = System.currentTimeMillis() - t0
            TestResult(true, "Connected in ${"%.1f".format(ms / 1000.0)}s · “$reply”", ms)
        } catch (e: Exception) {
            TestResult(false, e.message ?: "Connection failed", System.currentTimeMillis() - t0)
        }
    }

    fun generate(system: String, examples: List<Pair<String, String>>, user: String): String {
        val cfg = config(appCtx) ?: error("Not configured")
        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system").put("content", system))
        for ((u, a) in examples) {
            msgs.put(JSONObject().put("role", "user").put("content", u))
            msgs.put(JSONObject().put("role", "assistant").put("content", a))
        }
        msgs.put(JSONObject().put("role", "user").put("content", user))
        return chat(cfg, msgs)
    }

    fun generate(prefix: String, suffix: String): String =
        generate(prefix, emptyList(), suffix)

    fun generateOnce(system: String, user: String): String =
        generate(system, emptyList(), user).trim()

    fun awaitReady(timeoutMs: Long) {}
    fun warm(prefix: String) {}
    @Synchronized fun isWarm(prefix: String) = true
}
