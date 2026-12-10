package com.hackquant.steward

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudAiTest {

    @Test
    fun normalizeBaseUrlHandlesCommonUserInputs() {
        assertEquals("https://openrouter.ai/api/v1", Llm.normalizeBaseUrl("  https://openrouter.ai/api/v1/  "))
        assertEquals("https://openrouter.ai/api/v1", Llm.normalizeBaseUrl("https://openrouter.ai/api/v1/chat/completions"))
        assertEquals("https://api.openai.com/v1", Llm.normalizeBaseUrl("api.openai.com/v1"))
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai",
            Llm.normalizeBaseUrl("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"),
        )
        assertEquals("http://192.168.1.10:11434/v1", Llm.normalizeBaseUrl("http://192.168.1.10:11434/v1/"))
        assertEquals("", Llm.normalizeBaseUrl("   "))
    }

    @Test
    fun endpointUrlAppendsChatCompletionsOnce() {
        assertEquals(
            "https://openrouter.ai/api/v1/chat/completions",
            Llm.endpointUrl("https://openrouter.ai/api/v1/chat/completions"),
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            Llm.endpointUrl("https://api.openai.com/v1/"),
        )
    }

    @Test
    fun providerDetectionAndReadinessWork() {
        assertEquals(Llm.Provider.OPENROUTER, Llm.Provider.detect("https://openrouter.ai/api/v1"))
        assertEquals(Llm.Provider.OPENAI, Llm.Provider.detect("https://api.openai.com/v1"))
        assertEquals(Llm.Provider.GEMINI, Llm.Provider.detect("https://generativelanguage.googleapis.com/v1beta/openai"))
        assertEquals(Llm.Provider.GROQ, Llm.Provider.detect("https://api.groq.com/openai/v1"))
        assertEquals(Llm.Provider.FREEAI, Llm.Provider.detect("https://www.freeai.com/api/v1"))
        assertEquals(Llm.Provider.CUSTOM, Llm.Provider.detect("http://localhost:11434/v1"))

        assertFalse(Llm.Config("https://openrouter.ai/api/v1", "", "openai/gpt-oss-20b:free").isReady)
        assertTrue(Llm.Config("https://openrouter.ai/api/v1", "sk-or-123", "openai/gpt-oss-20b:free").isReady)
        assertTrue(Llm.Config("http://192.168.1.5:11434/v1", "", "llama3.2").isReady)
    }

    @Test
    fun extractContentSupportsStringAndArrayParts() {
        val stringResp = """{"choices":[{"message":{"content":"{\"intent\":\"smalltalk\",\"actions\":[]}"}}]}"""
        assertEquals("""{"intent":"smalltalk","actions":[]}""", Llm.extractContent(stringResp))

        val arrayResp = """{"choices":[{"message":{"content":[{"type":"text","text":"OK"},{"type":"text","text":"!"}]}}]}"""
        assertEquals("OK!", Llm.extractContent(arrayResp))
    }

    @Test
    fun parseErrorExtractsProviderMessage() {
        val openAiErr = """{"error":{"message":"Incorrect API key provided","type":"invalid_request_error"}}"""
        assertEquals("HTTP 401: Incorrect API key provided", Llm.parseError(401, openAiErr))
        assertEquals("HTTP 502: Bad Gateway", Llm.parseError(502, "Bad Gateway"))
    }

    @Test
    fun agentParseFullHandlesCodeFencesAndTrailingBraces() {
        val fenced = """
            ```json
            {"intent":"plan","actions":[{"tool":"reply","text":"Passing this to Alex {soon}","decides":false}],"rule":2}
            ```
            Note: trailing {braces} should be ignored.
        """.trimIndent()
        val parsed = Agent.parseFull(fenced)
        assertEquals("plan", parsed.intent)
        assertEquals(2, parsed.rule)
        assertEquals(1, parsed.actions.length())
        assertEquals("reply", parsed.actions.getJSONObject(0).getString("tool"))
    }

    @Test
    fun defaultAssistantNameIsKbot() {
        assertEquals("K.bot", Config().botName)
    }

    @Test
    fun systemPromptProvidesMinimalHelpfulGuidance() {
        val c = Config(userName = "Kingsley", botName = "K.bot")
        val p = Agent.systemPrompt(c)
        assertFalse(p.isBlank())
        assertTrue(p.contains("helpful"))
        assertTrue(p.contains("naturally"))
    }
}
