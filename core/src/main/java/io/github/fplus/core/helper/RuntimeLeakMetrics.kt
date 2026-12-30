// Kotlin · RuntimeLeakMetrics.kt · Android API 24+ / Xposed · JDK 17
package io.github.fplus.core.helper

import android.os.SystemClock
import com.freegang.ktutils.log.KLogCat

/**
 * 轻量运行时泄漏计数（诊断用，默认开启）。
 *
 * 只做 O(1) 计数，不抓现场、不每帧/每次 bind 打日志；由 [io.github.fplus.core.hook.HVideoViewHolder]
 * 的 onPause 触发 [maybeLog]，30 秒最多输出一行 logcat，用于测量模块自身监听器/map 的累积情况。
 * 计数器由主线程写入（OnPreDraw 回调、ViewHolder 生命周期），输出也在主线程。
 */
object RuntimeLeakMetrics {
    private const val TAG = "RuntimeLeakMetrics"
    private const val LOG_INTERVAL_MS = 30_000L

    /** 默认开启；需要关闭时置 false（所有记录与输出直接返回）。 */
    @Volatile
    var enabled: Boolean = true

    @Volatile
    var onDrawMapsSize: Int = 0

    @Volatile
    var keywordLayoutScansSize: Int = 0

    @Volatile
    var keywordTargetsSize: Int = 0

    @Volatile
    var onPauseClearCount: Long = 0L

    @Volatile
    var removeOnDrawFailed: Long = 0L

    @Volatile
    var pruneDetachFailed: Long = 0L

    @Volatile
    var bottomTabListenerRegistered: Long = 0L

    @Volatile
    var aigcBindCountsSize: Int = 0

    private var preDrawCallbacksTotal: Long = 0L
    private var lastLoggedTotal: Long = 0L
    private var lastLogAt: Long = 0L

    fun onPreDraw() {
        if (!enabled) return
        preDrawCallbacksTotal++
    }

    fun onPauseClear() {
        if (!enabled) return
        onPauseClearCount++
    }

    fun onRemoveFailed() {
        if (!enabled) return
        removeOnDrawFailed++
    }

    fun onPruneDetach() {
        if (!enabled) return
        pruneDetachFailed++
    }

    fun onBottomTabListenerRegistered() {
        if (!enabled) return
        bottomTabListenerRegistered++
    }

    fun maybeLog(force: Boolean = false) {
        if (!enabled) return
        val now = SystemClock.uptimeMillis()
        if (!force && lastLogAt != 0L && now - lastLogAt < LOG_INTERVAL_MS) return
        val total = preDrawCallbacksTotal
        val delta = total - lastLoggedTotal
        lastLoggedTotal = total
        lastLogAt = now
        KLogCat.tagI(
            TAG,
            "onDrawMaps=$onDrawMapsSize keywordScans=$keywordLayoutScansSize targets=$keywordTargetsSize " +
                "preDraw/30s=$delta onPauseClear=$onPauseClearCount removeFail=$removeOnDrawFailed " +
                "pruneDetach=$pruneDetachFailed bottomTab=$bottomTabListenerRegistered " +
                "aigcBindCounts=$aigcBindCountsSize",
        )
    }
}
