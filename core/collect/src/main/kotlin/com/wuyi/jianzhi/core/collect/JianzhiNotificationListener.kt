package com.wuyi.jianzhi.core.collect

import android.service.notification.NotificationListenerService

/**
 * 仅用作 MediaSessionManager.getActiveSessions 的授权组件，不读取通知内容。
 */
class JianzhiNotificationListener : NotificationListenerService()
