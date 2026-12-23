package com.wuyi.jianzhi.core.collect

import android.content.ComponentName
import android.content.Context
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState

/**
 * 后台音频采样：通过 MediaSessionManager 查询正在播放的多媒体应用。
 * 需要用户授予「通知使用权」；未授权时返回 null，不崩溃。
 */
class MediaCollector(context: Context) {
    private val msm = context.applicationContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
    private val component = ComponentName(context.packageName, JianzhiNotificationListener::class.java.name)

    fun playingPackage(): String? {
        val sessions = try {
            msm?.getActiveSessions(component) ?: return null
        } catch (e: SecurityException) {
            return null
        } catch (e: Exception) {
            return null
        }
        for (s in sessions) {
            val state = s.playbackState?.state ?: continue
            if (state == PlaybackState.STATE_PLAYING) {
                return s.packageName
            }
        }
        return null
    }
}
