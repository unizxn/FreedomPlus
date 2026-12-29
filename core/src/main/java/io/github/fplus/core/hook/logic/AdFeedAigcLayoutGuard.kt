// Kotlin · AdFeedAigcLayoutGuard.kt · Android / Xposed · AIGC 组件选择前布局判定
package io.github.fplus.core.hook.logic

/**
 * 判断 AIGC 提示条组件是否因当前布局不兼容而应跳过加载。
 *
 * 41.5.0（41509900）反编译：AdFeedAigcComponent（com.ss.android.ugc.aweme.ad.feed.aigc）
 * 的 onBind LJJI 依赖容器 wj 下的 omm/4tm/6v=/ogv/4jk/gz3 子 View，转发布局缺少这些节点时
 * Intrinsics.checkNotNull 会抛 NPE；组件选择阶段若先确认布局缺失，可直接不加载该组件，
 * 保持 ViewHolder 与其它组件正常绑定。
 */
object AdFeedAigcLayoutGuard {
    const val CONTAINER_NAME = "wj"
    val REQUIRED_VIEW_NAMES: List<String> = listOf(
        "omm",
        "4tm",
        "6v=",
        "ogv",
        "4jk",
        "gz3",
    )

    /**
     * 41.5.0（41509900）resources.arsc 实测 ID。
     * 资源名混淆后（数字开头/含等号）Resources.getIdentifier 可能返回 0，用固定 ID 兜底。
     */
    val FALLBACK_IDS: Map<String, Int> = mapOf(
        CONTAINER_NAME to 0x7f0a03f1,
        "omm" to 0x7f0a6274,
        "4tm" to 0x7f0ac8eb,
        "6v=" to 0x7f0ad617,
        "ogv" to 0x7f0a618b,
        "4jk" to 0x7f0ac751,
        "gz3" to 0x7f0a317c,
    )

    data class LayoutProbe(
        val containerPresent: Boolean,
        val missingViews: List<String>,
    )

    /** probe 为 null 表示布局/资源未解析成功：fail-open，不跳过。 */
    fun shouldSkip(probe: LayoutProbe?): Boolean {
        if (probe == null) return false
        if (!probe.containerPresent) return true
        return probe.missingViews.isNotEmpty()
    }
}
