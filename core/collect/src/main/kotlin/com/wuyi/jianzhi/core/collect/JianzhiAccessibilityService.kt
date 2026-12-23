package com.wuyi.jianzhi.core.collect

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * 窗口校正：只记录当前窗口所属应用包名与页面类名，不读取页面文字或输入内容。
 */
class JianzhiAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        CollectorState.onWindowChanged(pkg, event.className?.toString())
    }

    override fun onInterrupt() = Unit
}
