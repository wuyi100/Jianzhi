package com.wuyi.jianzhi.core.collect

import com.wuyi.jianzhi.core.engine.Session
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 服务与界面之间的轻量共享状态：当前尚未闭合的时段，用于首页实时统计。
 */
object CollectorState {
    private val _openSessions = MutableStateFlow<List<Session>>(emptyList())
    val openSessions: StateFlow<List<Session>> = _openSessions

    @Volatile
    var lastWindowPackage: String? = null
        private set
    @Volatile
    var lastWindowClass: String? = null
        private set

    fun updateOpen(sessions: List<Session>) {
        _openSessions.value = sessions
    }

    fun clearOpen() {
        _openSessions.value = emptyList()
    }

    fun onWindowChanged(pkg: String?, cls: String?) {
        lastWindowPackage = pkg
        lastWindowClass = cls
    }
}
