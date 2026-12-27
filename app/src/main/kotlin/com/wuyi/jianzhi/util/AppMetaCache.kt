package com.wuyi.jianzhi.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 进程级共享应用元信息缓存（标签 + 字节级图标 LruCache）。
 * - label 全量内存缓存（361 个应用仅约数 KB）；
 * - icon 强制解码为 ARGB_8888，按实际分配字节数限制在 8 MiB 内，entryRemoved 绝不 recycle()；
 * - 监听包增删替换与系统语言变化，并使用 per-package 世代号防止失效与异步写入竞争。
 */
object AppMetaCache {
    private const val ICON_CACHE_BYTES = 8 * 1024 * 1024 // 8 MiB
    private const val ICON_SIZE_PX = 96

    private val labelCache = ConcurrentHashMap<String, String>()
    private val missingIconSet = ConcurrentHashMap.newKeySet<String>()
    private val pkgGeneration = ConcurrentHashMap<String, AtomicInteger>()
    private val iconCache = object : LruCache<String, ImageBitmap>(ICON_CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width * value.height * 4).coerceAtLeast(1)
    }

    @Volatile
    private var pkgReceiverRegistered = false
    @Volatile
    private var localeReceiverRegistered = false

    private fun genOf(pkg: String): Int = pkgGeneration[pkg]?.get() ?: 0

    fun ensureReceiver(context: Context) {
        if (pkgReceiverRegistered && localeReceiverRegistered) return
        synchronized(this) {
            val app = context.applicationContext
            if (!pkgReceiverRegistered) {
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
                pkgReceiverRegistered = runCatching {
                    ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
                }.isSuccess
            }
            if (!localeReceiverRegistered) {
                val localeFilter = IntentFilter(Intent.ACTION_LOCALE_CHANGED)
                val localeReceiver = object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context?, intent: Intent?) {
                        labelCache.clear()
                    }
                }
                localeReceiverRegistered = runCatching {
                    ContextCompat.registerReceiver(app, localeReceiver, localeFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
                }.isSuccess
            }
        }
    }

    fun getCachedLabel(pkg: String): String? = labelCache[pkg]

    fun getCachedIcon(pkg: String): ImageBitmap? = iconCache.get(pkg)

    fun putLabel(pkg: String, label: String) {
        if (label.isNotBlank()) labelCache[pkg] = label
    }

    fun invalidate(pkg: String) {
        pkgGeneration.getOrPut(pkg) { AtomicInteger(0) }.incrementAndGet()
        labelCache.remove(pkg)
        iconCache.remove(pkg)
        missingIconSet.remove(pkg)
    }

    fun clearAll() {
        for (gen in pkgGeneration.values) gen.incrementAndGet()
        labelCache.clear()
        iconCache.evictAll()
        missingIconSet.clear()
    }

    suspend fun loadLabel(context: Context, pkg: String): String {
        labelCache[pkg]?.let { return it }
        return withContext(Dispatchers.IO) {
            labelCache[pkg]?.let { return@withContext it }
            val startGen = genOf(pkg)
            val label = try {
                val pm = context.applicationContext.packageManager
                val ai = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(ai).toString().ifBlank { pkg }
            } catch (e: PackageManager.NameNotFoundException) {
                pkg
            } catch (e: Exception) {
                return@withContext pkg
            }
            if (genOf(pkg) == startGen) labelCache[pkg] = label
            label
        }
    }

    suspend fun loadIcon(context: Context, pkg: String, sizePx: Int = ICON_SIZE_PX): ImageBitmap? {
        iconCache.get(pkg)?.let { return it }
        if (pkg in missingIconSet) return null
        val target = sizePx.coerceAtLeast(1)
        return withContext(Dispatchers.IO) {
            iconCache.get(pkg)?.let { return@withContext it }
            if (pkg in missingIconSet) return@withContext null
            val startGen = genOf(pkg)
            val bmp = try {
                val pm = context.applicationContext.packageManager
                val ai = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationIcon(ai).toBitmap(target, target, Bitmap.Config.ARGB_8888).asImageBitmap()
            } catch (e: PackageManager.NameNotFoundException) {
                if (genOf(pkg) == startGen) missingIconSet.add(pkg)
                return@withContext null
            } catch (e: Throwable) {
                return@withContext null
            }
            if (genOf(pkg) == startGen) iconCache.put(pkg, bmp)
            bmp
        }
    }

    suspend fun loadIdentity(context: Context, pkg: String, sizePx: Int = ICON_SIZE_PX): Pair<String, ImageBitmap?> {
        val cachedLabel = labelCache[pkg]
        val cachedIcon = iconCache.get(pkg)
        if (cachedLabel != null && (cachedIcon != null || pkg in missingIconSet)) {
            return cachedLabel to cachedIcon
        }
        val target = sizePx.coerceAtLeast(1)
        return withContext(Dispatchers.IO) {
            val startGen = genOf(pkg)
            val pm = context.applicationContext.packageManager
            val ai: ApplicationInfo = try {
                pm.getApplicationInfo(pkg, 0)
            } catch (e: PackageManager.NameNotFoundException) {
                if (genOf(pkg) == startGen) {
                    labelCache.putIfAbsent(pkg, pkg)
                    missingIconSet.add(pkg)
                }
                return@withContext pkg to null
            } catch (e: Exception) {
                return@withContext (labelCache[pkg] ?: pkg) to iconCache.get(pkg)
            }
            val label = labelCache[pkg] ?: runCatching {
                pm.getApplicationLabel(ai).toString().ifBlank { pkg }
            }.getOrDefault(pkg).also { if (genOf(pkg) == startGen) labelCache[pkg] = it }
            val icon = iconCache.get(pkg) ?: if (pkg in missingIconSet) null else {
                runCatching {
                    pm.getApplicationIcon(ai).toBitmap(target, target, Bitmap.Config.ARGB_8888).asImageBitmap()
                }.getOrNull()?.also { if (genOf(pkg) == startGen) iconCache.put(pkg, it) }
            }
            label to icon
        }
    }
}
