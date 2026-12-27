package com.wuyi.jianzhi.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * 进程级共享应用元信息缓存（标签 + 字节级图标 LruCache）。
 * - label 全量内存缓存（361 个应用仅约数 KB）；
 * - icon 按实际分配字节数限制在 8 MiB 内，entryRemoved 绝不 recycle() 以免正在渲染的 Image 崩溃；
 * - 监听包增删替换与系统语言变化，精准失效对应条目。
 */
object AppMetaCache {
    private const val ICON_CACHE_BYTES = 8 * 1024 * 1024 // 8 MiB
    private const val ICON_SIZE_PX = 96

    private val labelCache = ConcurrentHashMap<String, String>()
    private val missingIconSet = ConcurrentHashMap.newKeySet<String>()
    private val iconCache = object : LruCache<String, ImageBitmap>(ICON_CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width * value.height * 4).coerceAtLeast(1)
    }

    @Volatile
    private var receiverRegistered = false

    fun ensureReceiver(context: Context) {
        if (receiverRegistered) return
        synchronized(this) {
            if (receiverRegistered) return
            val app = context.applicationContext
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            }
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    val pkg = intent?.data?.schemeSpecificPart ?: return
                    invalidate(pkg)
                }
            }
            runCatching {
                ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            }
            val localeFilter = IntentFilter(Intent.ACTION_LOCALE_CHANGED)
            val localeReceiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    labelCache.clear()
                }
            }
            runCatching {
                ContextCompat.registerReceiver(app, localeReceiver, localeFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
            }
            receiverRegistered = true
        }
    }

    fun getCachedLabel(pkg: String): String? = labelCache[pkg]

    fun getCachedIcon(pkg: String): ImageBitmap? = iconCache.get(pkg)

    fun putLabel(pkg: String, label: String) {
        if (label.isNotBlank()) labelCache[pkg] = label
    }

    fun invalidate(pkg: String) {
        labelCache.remove(pkg)
        iconCache.remove(pkg)
        missingIconSet.remove(pkg)
    }

    fun clearAll() {
        labelCache.clear()
        iconCache.evictAll()
        missingIconSet.clear()
    }

    suspend fun loadLabel(context: Context, pkg: String): String {
        labelCache[pkg]?.let { return it }
        return withContext(Dispatchers.IO) {
            labelCache[pkg]?.let { return@withContext it }
            val label = runCatching {
                val pm = context.applicationContext.packageManager
                val ai = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(ai).toString().ifBlank { pkg }
            }.getOrDefault(pkg)
            labelCache[pkg] = label
            label
        }
    }

    suspend fun loadIcon(context: Context, pkg: String, sizePx: Int = ICON_SIZE_PX): ImageBitmap? {
        iconCache.get(pkg)?.let { return it }
        if (pkg in missingIconSet) return null
        return withContext(Dispatchers.IO) {
            iconCache.get(pkg)?.let { return@withContext it }
            if (pkg in missingIconSet) return@withContext null
            val bmp = runCatching {
                val pm = context.applicationContext.packageManager
                val ai = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationIcon(ai).toBitmap(sizePx, sizePx).asImageBitmap()
            }.getOrNull()
            if (bmp != null) {
                iconCache.put(pkg, bmp)
            } else {
                missingIconSet.add(pkg)
            }
            bmp
        }
    }

    suspend fun loadIdentity(context: Context, pkg: String, sizePx: Int = ICON_SIZE_PX): Pair<String, ImageBitmap?> {
        val cachedLabel = labelCache[pkg]
        val cachedIcon = iconCache.get(pkg)
        if (cachedLabel != null && (cachedIcon != null || pkg in missingIconSet)) {
            return cachedLabel to cachedIcon
        }
        return withContext(Dispatchers.IO) {
            val pm = context.applicationContext.packageManager
            val ai: ApplicationInfo? = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
            if (ai == null) {
                labelCache.putIfAbsent(pkg, pkg)
                missingIconSet.add(pkg)
                return@withContext pkg to null
            }
            val label = labelCache[pkg] ?: runCatching {
                pm.getApplicationLabel(ai).toString().ifBlank { pkg }
            }.getOrDefault(pkg).also { labelCache[pkg] = it }
            val icon = iconCache.get(pkg) ?: if (pkg in missingIconSet) null else {
                runCatching { pm.getApplicationIcon(ai).toBitmap(sizePx, sizePx).asImageBitmap() }
                    .getOrNull()
                    ?.also { iconCache.put(pkg, it) }
                    ?: run {
                        missingIconSet.add(pkg)
                        null
                    }
            }
            label to icon
        }
    }
}
