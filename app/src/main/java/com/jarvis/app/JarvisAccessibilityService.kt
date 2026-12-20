package com.jarvis.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Os "olhos e mãos" do Jarvis: lê a tela e executa toques, digitação e rolagem. */
class JarvisAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile var instance: JarvisAccessibilityService? = null
    }

    private val nodes = mutableListOf<AccessibilityNodeInfo>()

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    /** Descreve a tela atual como texto, numerando os elementos relevantes. */
    @Synchronized
    fun snapshot(): String {
        nodes.clear()
        val root = rootInActiveWindow ?: return "(tela indisponível)"
        val sb = StringBuilder("app: ${root.packageName}\n")
        walk(root, sb)
        return sb.toString().take(4500)
    }

    private fun walk(n: AccessibilityNodeInfo, sb: StringBuilder) {
        if (!n.isVisibleToUser) return
        val label = (n.text ?: n.contentDescription)?.toString()?.replace("\n", " ")
        val interesting = n.isClickable || n.isEditable || n.isScrollable || n.isCheckable ||
            !label.isNullOrBlank()
        if (interesting) {
            sb.append("[").append(nodes.size).append("] ")
                .append(n.className?.toString()?.substringAfterLast('.') ?: "View")
            if (!label.isNullOrBlank()) sb.append(" \"").append(label.take(80)).append("\"")
            if (n.isClickable) sb.append(" clicável")
            if (n.isEditable) sb.append(" editável")
            if (n.isScrollable) sb.append(" rolável")
            if (n.isChecked) sb.append(" marcado")
            sb.append('\n')
            nodes.add(n)
        }
        for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, sb) }
    }

    @Synchronized
    fun tap(id: Int): Boolean {
        val n = nodes.getOrNull(id) ?: return false
        var cur: AccessibilityNodeInfo? = n
        while (cur != null) {
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            cur = cur.parent
        }
        val r = Rect()
        n.getBoundsInScreen(r)
        return gesture(r.centerX().toFloat(), r.centerY().toFloat(), r.centerX().toFloat(), r.centerY().toFloat(), 50)
    }

    @Synchronized
    fun typeText(id: Int, text: String, submit: Boolean): Boolean {
        val n = nodes.getOrNull(id) ?: return false
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (ok && submit) {
            n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return ok
    }

    fun scroll(direction: String): Boolean {
        val m = resources.displayMetrics
        val w = m.widthPixels.toFloat()
        val h = m.heightPixels.toFloat()
        return when (direction) {
            "down" -> gesture(w / 2, h * 0.75f, w / 2, h * 0.25f, 350)
            "up" -> gesture(w / 2, h * 0.25f, w / 2, h * 0.75f, 350)
            "left" -> gesture(w * 0.8f, h / 2, w * 0.2f, h / 2, 350)
            "right" -> gesture(w * 0.2f, h / 2, w * 0.8f, h / 2, 350)
            else -> false
        }
    }

    fun system(action: String): Boolean = when (action) {
        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        "lock" -> performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        "screenshot" -> performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        else -> false
    }

    private fun gesture(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean {
        val p = Path().apply { moveTo(x1, y1); if (x1 != x2 || y1 != y2) lineTo(x2, y2) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, durationMs))
            .build()
        return dispatchGesture(g, null, null)
    }
}
