package com.jarvis.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

/** Ferramentas que o Claude pode chamar para controlar o celular. */
object Tools {

    private fun p(type: String, desc: String, enum: List<String>? = null) =
        JSONObject().put("type", type).put("description", desc).apply {
            if (enum != null) put("enum", JSONArray(enum))
        }

    private fun tool(name: String, desc: String, props: JSONObject = JSONObject(), req: List<String> = emptyList()) =
        JSONObject().put("name", name).put("description", desc).put(
            "input_schema",
            JSONObject().put("type", "object").put("properties", props).put("required", JSONArray(req))
        )

    val definitions: JSONArray = JSONArray().apply {
        put(tool("read_screen", "Lê a tela atual. Cada elemento tem um [id] para usar em tap e type_text."))
        put(tool("open_app", "Abre um aplicativo pelo nome (ex.: WhatsApp, Chrome, Configurações).",
            JSONObject().put("name", p("string", "Nome do app")), listOf("name")))
        put(tool("tap", "Toca em um elemento da tela pelo id.",
            JSONObject().put("id", p("integer", "id do elemento")), listOf("id")))
        put(tool("type_text", "Digita texto em um campo editável (substitui o conteúdo).",
            JSONObject()
                .put("id", p("integer", "id do campo"))
                .put("text", p("string", "Texto a digitar"))
                .put("submit", p("boolean", "Pressionar Enter/Buscar depois de digitar")),
            listOf("id", "text")))
        put(tool("scroll", "Rola a tela.",
            JSONObject().put("direction", p("string", "Direção do gesto de rolagem", listOf("up", "down", "left", "right"))),
            listOf("direction")))
        put(tool("system", "Ações do sistema: voltar, início, recentes, notificações, configurações rápidas, bloquear, captura de tela.",
            JSONObject().put("action", p("string", "Ação", listOf("back", "home", "recents", "notifications", "quick_settings", "lock", "screenshot"))),
            listOf("action")))
        put(tool("open_url", "Abre um link ou pesquisa no navegador.",
            JSONObject().put("url", p("string", "URL completa")), listOf("url")))
        put(tool("call", "Liga para um número de telefone.",
            JSONObject().put("number", p("string", "Número com DDD")), listOf("number")))
        put(tool("wait", "Espera alguns segundos (carregamentos).",
            JSONObject().put("seconds", p("integer", "1 a 10")), listOf("seconds")))
    }

    suspend fun execute(ctx: Context, name: String, input: JSONObject): String {
        val svc = JarvisAccessibilityService.instance
        val needsSvc = name in setOf("read_screen", "tap", "type_text", "scroll", "system")
        val result: String = if (needsSvc && svc == null) {
            "ERRO: o serviço de acessibilidade do Jarvis está desativado."
        } else when (name) {
            "read_screen" -> "ok"
            "open_app" -> openApp(ctx, input.getString("name")).let {
                if (it == "ok") "ok: o app foi aberto. NÃO chame open_app de novo; a tela abaixo já é a dele." else it
            }
            "tap" -> flag(svc!!.tap(input.getInt("id")), "toque")
            "type_text" -> flag(
                svc!!.typeText(input.getInt("id"), input.getString("text"), input.optBoolean("submit", false)),
                "digitação"
            )
            "scroll" -> flag(svc!!.scroll(input.getString("direction")), "rolagem")
            "system" -> flag(svc!!.system(input.getString("action")), "ação do sistema")
            "open_url" -> startIntent(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(input.getString("url"))))
            "call" -> call(ctx, input.getString("number"))
            "wait" -> { delay(input.optInt("seconds", 2).coerceIn(1, 10) * 1000L); "ok" }
            else -> "ERRO: ferramenta desconhecida."
        }
        delay(if (name == "open_app" || name == "open_url") 2000 else 500)
        val screen = JarvisAccessibilityService.instance?.snapshot() ?: "(acessibilidade desativada)"
        return "$result\n\nTELA ATUAL:\n$screen"
    }

    private fun flag(ok: Boolean, what: String) = if (ok) "ok" else "ERRO: $what falhou."

    private fun startIntent(ctx: Context, i: Intent): String = try {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i); "ok"
    } catch (e: Exception) { "ERRO: ${e.message}" }

    private fun call(ctx: Context, number: String): String {
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val action = if (granted) Intent.ACTION_CALL else Intent.ACTION_DIAL
        return startIntent(ctx, Intent(action, Uri.parse("tel:" + Uri.encode(number))))
    }

    private fun norm(s: String) =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    private fun openApp(ctx: Context, name: String): String {
        val pm = ctx.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val target = norm(name)
        val match = pm.queryIntentActivities(launcher, 0)
            .map { it to norm(it.loadLabel(pm).toString()) }
            .filter { it.second.contains(target) || target.contains(it.second) }
            .minByOrNull { kotlin.math.abs(it.second.length - target.length) }
            ?: return "ERRO: app '$name' não encontrado."
        val intent = pm.getLaunchIntentForPackage(match.first.activityInfo.packageName)
            ?: return "ERRO: não foi possível abrir '$name'."
        return startIntent(ctx, intent)
    }
}
