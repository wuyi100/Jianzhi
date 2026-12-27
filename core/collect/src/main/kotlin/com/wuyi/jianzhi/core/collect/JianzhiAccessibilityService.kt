package com.wuyi.jianzhi.core.collect

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import com.wuyi.jianzhi.core.data.ProRuntimeConfig

/**
 * 窗口校正：只记录当前窗口所属应用包名与页面类名，不读取页面文字或输入内容。
 */
class JianzhiAccessibilityService : AccessibilityService() {
    private var proConfig: ProRuntimeConfig? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (proConfig == null) proConfig = ProRuntimeConfig(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val cfg = proConfig ?: ProRuntimeConfig(this).also { proConfig = it }
        // v0.3.0 REQ-009：source.accessibility_placeholder 关闭时不处理窗口校正事件。
        if (!cfg.isModuleEnabled("source.accessibility_placeholder")) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        CollectorState.onWindowChanged(pkg, event.className?.toString())
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        proConfig?.close()
        proConfig = null
        super.onDestroy()
    }
}
