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

/** Cérebro do Jarvis: laço de agente com a API do Google Gemini (plano grátis) e uso de ferramentas. */
object Agent {
    private val MODELS = listOf("gemini-flash-latest", "gemini-2.5-flash", "gemini-2.5-flash-lite")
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
- Depois de open_app com sucesso o app JÁ está aberto: nunca abra o mesmo app de novo, apenas continue pela tela recebida (use wait se a tela parecer antiga).
- Se algo falhar duas vezes, explique o problema ao usuário em vez de insistir."""

    private fun declarations(): JSONArray {
        val out = JSONArray()
        val defs = Tools.definitions
        for (i in 0 until defs.length()) {
            val d = defs.getJSONObject(i)
            val decl = JSONObject().put("name", d.getString("name")).put("description", d.getString("description"))
            val schema = d.getJSONObject("input_schema")
            if (schema.getJSONObject("properties").length() > 0) {
                val params = JSONObject().put("type", "object").put("properties", schema.getJSONObject("properties"))
                if (schema.getJSONArray("required").length() > 0) params.put("required", schema.getJSONArray("required"))
                decl.put("parameters", params)
            }
            out.put(decl)
        }
        return out
    }

    suspend fun run(ctx: Context, command: String): String = withContext(Dispatchers.IO) {
        val key = Prefs.apiKey(ctx)
        if (key.isBlank()) return@withContext "Configure sua chave de API no aplicativo Jarvis."
        val contents = JSONArray().put(
            JSONObject().put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", command)))
        )
        var lastSig = ""
        try {
            repeat(MAX_STEPS) {
                trimOldScreens(contents)
                val resp = callWithFallback(key, contents)
                val content = resp.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
                    ?: return@withContext "Não recebi resposta do Gemini."
                val parts = content.optJSONArray("parts") ?: JSONArray()
                contents.put(content)

                val results = JSONArray()
                val text = StringBuilder()
                for (i in 0 until parts.length()) {
                    val p = parts.getJSONObject(i)
                    val fc = p.optJSONObject("functionCall")
                    if (fc != null) {
                        val name = fc.getString("name")
                        val args = fc.optJSONObject("args") ?: JSONObject()
                        val sig = name + args.toString()
                        val out = if (sig == lastSig && name != "read_screen" && name != "wait") {
                            "Você acabou de fazer exatamente isso. Não repita: siga para o próximo passo ou responda ao usuário."
                        } else {
                            Tools.execute(ctx, name, args)
                        }
                        lastSig = sig
                        results.put(
                            JSONObject().put(
                                "functionResponse",
                                JSONObject().put("name", name).put("response", JSONObject().put("result", out))
                            )
                        )
                    } else if (p.has("text") && !p.optBoolean("thought", false)) {
                        text.append(p.getString("text")).append(' ')
                    }
                }
                if (results.length() == 0) return@withContext text.toString().trim().ifEmpty { "Pronto." }
                contents.put(JSONObject().put("role", "user").put("parts", results))
            }
            "Não consegui terminar a tarefa em poucos passos."
        } catch (e: Exception) {
            val m = e.message.orEmpty()
            if (m.startsWith("API 429")) "O limite grátis do Gemini foi atingido. Espere um minuto e tente de novo."
            else if (m.startsWith("API 503")) "O Gemini está sobrecarregado agora. Tente de novo em instantes."
            else "Ocorreu um erro: $m"
        }
    }

    /** Mantém só a tela mais recente no histórico: menos texto enviado = resposta bem mais rápida. */
    private fun trimOldScreens(contents: JSONArray) {
        var lastResult = -1
        for (i in 0 until contents.length()) {
            val parts = contents.getJSONObject(i).optJSONArray("parts") ?: continue
            if (parts.length() > 0 && parts.getJSONObject(0).has("functionResponse")) lastResult = i
        }
        for (i in 0 until lastResult) {
            val parts = contents.getJSONObject(i).optJSONArray("parts") ?: continue
            for (j in 0 until parts.length()) {
                val fr = parts.getJSONObject(j).optJSONObject("functionResponse") ?: continue
                val r = fr.optJSONObject("response") ?: continue
                val old = r.optString("result")
                val cut = old.indexOf("TELA ATUAL:")
                if (cut > 0) r.put("result", old.substring(0, cut).trim() + " (tela antiga omitida)")
                else if (cut == 0) r.put("result", "(tela antiga omitida)")
            }
        }
    }

    /** Se um modelo estiver sobrecarregado (503/429/500), tenta o próximo; repete a rodada uma vez. */
    private fun callWithFallback(key: String, contents: JSONArray): JSONObject {
        var last: RuntimeException? = null
        repeat(2) { round ->
            for (m in MODELS) {
                try {
                    return call(key, contents, m)
                } catch (e: RuntimeException) {
                    val msg = e.message.orEmpty()
                    if (msg.startsWith("API 503") || msg.startsWith("API 429") ||
                        msg.startsWith("API 500") || msg.startsWith("API 404")) last = e else throw e
                }
            }
            if (round == 0) Thread.sleep(2500)
        }
        throw last ?: RuntimeException("falha desconhecida")
    }

    private fun call(key: String, contents: JSONArray, model: String, fast: Boolean = true): JSONObject {
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM))))
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", declarations())))
            .put("contents", contents)
        if (fast) body.put("generationConfig", JSONObject()
            .put("thinkingConfig", JSONObject().put("thinkingBudget", 0)))
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .header("x-goog-api-key", key)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                if (fast && r.code == 400 && text.contains("hink")) return call(key, contents, model, false)
                throw RuntimeException("API ${r.code}: ${text.take(200)}")
            }
            return JSONObject(text)
        }
    }
}
