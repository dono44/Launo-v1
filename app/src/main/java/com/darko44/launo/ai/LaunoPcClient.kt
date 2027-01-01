package com.darko44.launo.ai

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Client HTTP vers le serveur llama.cpp du PC. Délais courts pour un retour plus réactif. */
object LaunoPcClient {
    private fun connection(url: String, apiKey: String, method: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 1800
        c.readTimeout = 45000
        c.setRequestProperty("Authorization", "Bearer $apiKey")
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        c.setRequestProperty("Accept", "application/json")
        return c
    }

    fun health(baseUrl: String, apiKey: String): Boolean {
        require(baseUrl.startsWith("http://") || baseUrl.startsWith("https://")) { "Adresse HTTP invalide" }
        val c = connection(baseUrl.trimEnd('/') + "/health", apiKey, "GET")
        return try { c.responseCode in 200..299 } finally { c.disconnect() }
    }

    fun chat(pcUrl: String, apiKey: String, message: String): String {
        require(pcUrl.startsWith("http://") || pcUrl.startsWith("https://")) { "Adresse HTTP invalide" }
        val endpoint = pcUrl.trimEnd('/') + "/v1/chat/completions"
        val body = JSONObject().apply {
            put("model", "launo-qwen3-8b")
            put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", "Tu es LAUNO, assistante personnelle. Réponds en français, naturellement et de façon concise. Va directement à la réponse."))
                .put(JSONObject().put("role", "user").put("content", message.take(5000))))
            put("temperature", 0.55)
            put("max_tokens", 320)
            put("stream", false)
        }.toString()
        val c = connection(endpoint, apiKey, "POST")
        return try {
            c.doOutput = true
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("HTTP $code : " + response.take(300))
            JSONObject(response).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").getString("content").trim()
                .ifBlank { throw IllegalStateException("Le serveur PC a renvoyé une réponse vide") }
        } finally { c.disconnect() }
    }
}
