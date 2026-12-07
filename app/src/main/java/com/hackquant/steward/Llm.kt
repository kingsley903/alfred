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
    val status = MutableStateFlow("Cloud model")
    val client = OkHttpClient.Builder().readTimeout(180, TimeUnit.SECONDS).build()

    @Volatile var modelName = "cloud"
        private set

    fun ready() = config(contextOrNull)?.apiKey?.isNotBlank() == true

    private var appCtx: Context? = null
    private fun contextOrNull(): Context? = appCtx

    fun init(ctx: Context) { appCtx = ctx.applicationContext }

    data class Config(val baseUrl: String, val apiKey: String, val model: String)

    fun config(ctx: Context?): Config? {
        val c = ctx ?: appCtx ?: return null
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val base = p.getString("base_url", "https://openrouter.ai/api/v1") ?: "https://openrouter.ai/api/v1"
        val key = p.getString("api_key", "") ?: ""
        val model = p.getString("model", "openai/gpt-oss-20b:free") ?: "openai/gpt-oss-20b:free"
        return Config(base.trimEnd('/'), key, model)
    }

    fun saveConfig(ctx: Context, baseUrl: String, apiKey: String, model: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("base_url", baseUrl).putString("api_key", apiKey).putString("model", model).apply()
        modelName = model
        status.value = "$model · ready"
    }

    private fun chat(messages: JSONArray): String {
        val cfg = config(appCtx) ?: error("not configured")
        if (cfg.apiKey.isBlank()) error("no api key")
        val body = JSONObject().put("model", cfg.model).put("messages", messages).toString()
        val req = Request.Builder().url("${cfg.baseUrl}/chat/completions")
            .addHeader("Authorization", "Bearer ${cfg.apiKey}")
            .addHeader("Content-Type", "application/json")
            .post(body.toRequestBody("application/json".toMediaType())).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("http ${resp.code}: ${resp.body?.string()}")
            val json = JSONObject(resp.body!!.string())
            return json.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
        }
    }

    fun generate(prefix: String, suffix: String): String {
        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system").put("content", prefix))
        msgs.put(JSONObject().put("role", "user").put("content", suffix))
        return chat(msgs)
    }

    fun generateOnce(system: String, user: String): String {
        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system").put("content", system))
        msgs.put(JSONObject().put("role", "user").put("content", user))
        return chat(msgs).trim()
    }

    fun load(ctx: Context) { init(ctx); modelName = config(ctx)?.model ?: modelName; status.value = if (ready()) "$modelName · ready" else "No API key set" }
    fun awaitReady(timeoutMs: Long) {}
    fun warm(prefix: String) {}
    @Synchronized fun isWarm(prefix: String) = true
}
