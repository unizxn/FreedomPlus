// Kotlin · RuntimeLeakMetrics.kt · Android API 24+ / Xposed · JDK 17
package io.github.fplus.core.helper

import android.os.SystemClock
import com.freegang.ktutils.log.KLogCat

/**
 * 轻量运行时泄漏计数（诊断用，默认开启）。
 *
 * 只做 O(1) 计数，不抓现场、不每帧/每次 bind 打日志；由 [io.github.fplus.core.hook.HVideoViewHolder]
 * 的 bind / onPause 触发 [maybeLog]，每 30 秒最多输出一行 logcat，用于测量模块自身监听器/map 的累积情况。
 * 计数器由主线程写入（OnPreDraw 回调、ViewHolder 生命周期），输出也在主线程。
 *
 * 输出字段：
 * - `onDrawMaps=当前/峰值`、`keywordScans=当前/峰值`、`targets=当前`
 * - `preDraw=窗口内回调次数@窗口毫秒`（首行只建基线不输出，后续窗口约 30s）
 * - `preDrawOrphan=已新增-已成功移除`、`scanOrphan=已新增-已成功移除`（窗口 VTO 上残留的监听器估算）
 * - `onPauseClear`、`removeFail`、`pruneDetach`、`bottomTab`、`aigcBindCounts`
 */
object RuntimeLeakMetrics {
    private const val TAG = "RuntimeLeakMetrics"
    private const val LOG_INTERVAL_MS = 30_000L

    /** 默认关闭；需要排查泄漏时置 true（所有记录与输出才会生效）。 */
    @Volatile
    var enabled: Boolean = false

    @Volatile
    var onDrawMapsSize: Int = 0

    @Volatile
    var onDrawMapsPeakSize: Int = 0

    @Volatile
    var keywordLayoutScansSize: Int = 0

    @Volatile
    var keywordLayoutScansPeakSize: Int = 0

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

    @Volatile
    var preDrawAdded: Long = 0L

    @Volatile
    var preDrawRemoved: Long = 0L

    @Volatile
    var keywordScanAdded: Long = 0L

    @Volatile
    var keywordScanRemoved: Long = 0L

    private var preDrawCallbacksTotal: Long = 0L
    private var lastLoggedTotal: Long = 0L
    private var lastLogAt: Long = 0L

    fun onPreDraw() {
        if (!enabled) return
        preDrawCallbacksTotal++
    }

    fun onPreDrawAdded() {
        if (!enabled) return
        preDrawAdded++
    }

    fun onPreDrawRemoved() {
        if (!enabled) return
        preDrawRemoved++
    }

    fun onKeywordScanAdded() {
        if (!enabled) return
        keywordScanAdded++
    }

    fun onKeywordScanRemoved() {
        if (!enabled) return
        keywordScanRemoved++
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

    fun updateOnDrawMapsSize(size: Int) {
        if (!enabled) return
        onDrawMapsSize = size
        if (size > onDrawMapsPeakSize) onDrawMapsPeakSize = size
    }

    fun updateKeywordLayoutScansSize(size: Int) {
        if (!enabled) return
        keywordLayoutScansSize = size
        if (size > keywordLayoutScansPeakSize) keywordLayoutScansPeakSize = size
    }

    fun maybeLog(force: Boolean = false) {
        if (!enabled) return
        val now = SystemClock.uptimeMillis()
        if (lastLogAt == 0L) {
            // 首行只建立窗口基线，避免把启动以来的累计值误当成 30s 增量。
            lastLogAt = now
            lastLoggedTotal = preDrawCallbacksTotal
            return
        }
        if (!force && now - lastLogAt < LOG_INTERVAL_MS) return
        val total = preDrawCallbacksTotal
        val delta = total - lastLoggedTotal
        val windowMs = now - lastLogAt
        lastLoggedTotal = total
        lastLogAt = now
        KLogCat.tagI(
            TAG,
            "onDrawMaps=$onDrawMapsSize/$onDrawMapsPeakSize " +
                "keywordScans=$keywordLayoutScansSize/$keywordLayoutScansPeakSize " +
                "targets=$keywordTargetsSize preDraw=$delta@${windowMs}ms " +
                "preDrawOrphan=${preDrawAdded - preDrawRemoved} " +
                "scanOrphan=${keywordScanAdded - keywordScanRemoved} " +
                "onPauseClear=$onPauseClearCount removeFail=$removeOnDrawFailed " +
                "pruneDetach=$pruneDetachFailed bottomTab=$bottomTabListenerRegistered " +
                "aigcBindCounts=$aigcBindCountsSize",
        )
    }
}
