package com.jarvis.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Cérebro do Jarvis: laço de agente com a API de mensagens do Claude e uso de ferramentas. */
object Agent {
    private const val MODEL = "claude-sonnet-5-5"
    private const val MAX_STEPS = 15

    private val client = OkHttpClient.Builder()
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    private const val SYSTEM = """Você é o Jarvis, um assistente de voz que controla o celular Android do usuário.
Você enxerga a tela como uma lista de elementos numerados e age com as ferramentas (abrir app, tocar, digitar, rolar, voltar etc.).
Regras:
- Faça o mínimo de passos. Depois de cada ação você recebe a tela atualizada.
- Sua resposta final será LIDA EM VOZ ALTA: uma ou duas frases curtas em português do Brasil, sem markdown, sem emojis.
- Para perguntas simples que não exigem controlar o celular, apenas responda.
- Nunca conclua compras, pagamentos, transferências, envio de mensagens a terceiros ou exclusão de dados sem confirmação explícita do usuário: prepare a ação, pare e peça confirmação na resposta final.
- Se algo falhar duas vezes, explique o problema ao usuário em vez de insistir."""

    suspend fun run(ctx: Context, command: String): String = withContext(Dispatchers.IO) {
        val key = Prefs.apiKey(ctx)
        if (key.isBlank()) return@withContext "Configure sua chave de API no aplicativo Jarvis."
        val messages = JSONArray().put(JSONObject().put("role", "user").put("content", command))
        try {
            repeat(MAX_STEPS) {
                val resp = call(key, messages)
                val content = resp.getJSONArray("content")
                messages.put(JSONObject().put("role", "assistant").put("content", content))
                if (resp.optString("stop_reason") != "tool_use") return@withContext textOf(content)

                val results = JSONArray()
                for (i in 0 until content.length()) {
                    val b = content.getJSONObject(i)
                    if (b.getString("type") == "tool_use") {
                        val out = Tools.execute(ctx, b.getString("name"), b.getJSONObject("input"))
                        results.put(
                            JSONObject().put("type", "tool_result")
                                .put("tool_use_id", b.getString("id"))
                                .put("content", out)
                        )
                    }
                }
                messages.put(JSONObject().put("role", "user").put("content", results))
            }
            "Não consegui terminar a tarefa em poucos passos."
        } catch (e: Exception) {
            "Ocorreu um erro: ${e.message}"
        }
    }

    private fun textOf(content: JSONArray): String {
        val sb = StringBuilder()
        for (i in 0 until content.length()) {
            val b = content.getJSONObject(i)
            if (b.getString("type") == "text") sb.append(b.getString("text")).append(' ')
        }
        return sb.toString().trim().ifEmpty { "Pronto." }
    }

    private fun call(key: String, messages: JSONArray): JSONObject {
        val body = JSONObject()
            .put("model", MODEL)
            .put("max_tokens", 1024)
            .put("system", SYSTEM)
            .put("tools", Tools.definitions)
            .put("messages", messages)
        val req = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .header("x-api-key", key)
            .header("anthropic-version", "2023-06-01")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw RuntimeException("API ${r.code}: ${text.take(200)}")
            return JSONObject(text)
        }
    }
}
