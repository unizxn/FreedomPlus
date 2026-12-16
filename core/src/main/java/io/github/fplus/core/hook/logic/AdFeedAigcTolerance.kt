// Kotlin · AdFeedAigcTolerance.kt · Android / Xposed · AIGC NPE 精确匹配
package io.github.fplus.core.hook.logic

/**
 * 判定是否为抖音 40.3.0 转发布局绑定 AIGC 提示条组件时的已知 NPE。
 *
 * 40.3.0 反编译特征：
 * - `AdFeedAigcComponent.LJJII`（onBind）对 `R.id.oul` / `oog` / `g0w` 等子 View
 *   做单参 `Intrinsics.checkNotNull(view)`，没有 message；布局缺少这些子 View 时抛出。
 * - `LJJIJLIJ`（unBind）只隐藏容器，不遍历子 View，与这条 NPE 不同源，故不匹配。
 */
object AdFeedAigcTolerance {
    const val CLASS_NAME = "com.ss.android.ugc.aweme.ad.feed.aigc.AdFeedAigcComponent"
    const val ON_BIND_METHOD = "LJJII"
    const val STACK_FRAME_LIMIT = 8

    fun isExpectedNpe(throwable: Throwable?): Boolean {
        if (throwable !is NullPointerException) return false
        if (throwable.message != null) return false
        return hasOnBindFrame(throwable)
    }

    fun hasOnBindFrame(throwable: Throwable, frameLimit: Int = STACK_FRAME_LIMIT): Boolean {
        val frames = throwable.stackTrace
        val limit = minOf(frames.size, frameLimit)
        for (index in 0 until limit) {
            val frame = frames[index]
            if (frame.methodName != ON_BIND_METHOD) continue
            if (isTargetClass(frame.className)) return true
        }
        return false
    }

    /** 前几帧摘要，用于诊断日志；不包含异常参数或宿主数据。 */
    fun topFrames(throwable: Throwable, limit: Int = 6): String =
        throwable.stackTrace.take(limit).joinToString(" <- ") { "${it.className}.${it.methodName}" }

    private fun isTargetClass(className: String): Boolean {
        if (className == CLASS_NAME) return true
        if (!className.startsWith(CLASS_NAME)) return false
        return className.length > CLASS_NAME.length && className[CLASS_NAME.length] == '$'
    }
}
