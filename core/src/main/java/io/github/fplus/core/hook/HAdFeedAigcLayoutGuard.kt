package io.github.fplus.core.hook

import android.view.View
import com.freegang.ktutils.app.KAppUtils
import com.freegang.ktutils.log.KLogCat
import io.github.fplus.core.base.BaseHook
import io.github.fplus.core.hook.logic.AdFeedAigcLayoutGuard
import io.github.fplus.core.hook.logic.AigcDiagnosticTrace
import io.github.xpler.core.XplerLog
import io.github.xpler.core.entity.NoneHook
import io.github.xpler.core.hookBlockRunning
import io.github.xpler.core.proxy.MethodParam

/**
 * 【AIGC 组件加载前布局检查】
 *
 * 40.3.0 实测：AIGC 组件按广告数据被选中，但转发布局缺少 oul/oog/g0w 等必需子 View，
 * 绑定后会抛 NPE。这里在 AdFeedComponentEnum.LIZ(provider) 进入缓存判定前检查
 * provider.getRootView()：布局缺容器/必需子 View 时仅把 AIGC 枚举判定短路为 false，
 * 不创建/绑定 AIGC 组件，其它组件与 ViewHolder 绑定流程继续。
 * @OnBefore 在 AbstractC1715880ulL.LIZ 之前执行，避免按 Aweme 缓存布局相关结果。
 */
class HAdFeedAigcLayoutGuard : BaseHook() {
    companion object {
        private const val TAG = "HAdFeedAigcLayoutGuard"
        private const val ENUM_CLASS = "com.ss.android.ugc.aweme.commercialize.feed.AdFeedComponentEnum"
        private const val AIGC_FIELD = "AIGC"
    }

    private var aigcEnum: Any? = null
    private var containerId: Int = 0
    private var requiredViewIds: Map<String, Int> = emptyMap()
    private var guardReady = false
    private var skipped = 0
    private var allowed = 0
    private var lastLogAt = 0L
    private var disabledLogged = false

    override fun setTargetClass(): Class<*> {
        val clazz = findClass(ENUM_CLASS)
        if (clazz == NoneHook::class.java) {
            trace(TAG, "WARN target not found host=${hostVersionName()}")
            return clazz
        }
        resolveGuard(clazz)
        return clazz
    }

    override fun onInit() {
        if (guardReady) {
            trace(
                TAG,
                "guard ready host=${hostVersionName()} container=0x${containerId.toString(16)} views=${requiredViewIds.size} " +
                    requiredViewIds.entries.joinToString(" ") { "${it.key}=0x${it.value.toString(16)}" },
            )
        }
    }

    @OnBefore("LIZ")
    fun onComponentSelectBefore(params: MethodParam) {
        hookBlockRunning(params) {
            if (!guardReady) {
                if (!disabledLogged) {
                    disabledLogged = true
                    trace(TAG, "WARN guard not ready, allow without check host=${hostVersionName()}")
                }
                return
            }
            if (params.thisObject !== aigcEnum) return
            val provider = params.args.firstOrNull()
            if (provider == null) {
                trace(TAG, "WARN AIGC select without provider host=${hostVersionName()}")
                return
            }
            val rootView = rootViewOf(provider)
            if (rootView == null) {
                trace(TAG, "WARN AIGC rootView unavailable provider=${provider.javaClass.name} aweme=${awemeIdOf(provider)} host=${hostVersionName()}")
                return
            }
            val probe = probe(rootView)
            val skip = AdFeedAigcLayoutGuard.shouldSkip(probe)
            val decision = if (skip) "skip" else "allow"
            val container = rootView.findViewById<View>(containerId)
            val containerDesc = if (container != null) "found@" + System.identityHashCode(container) else "missing"
            val missingDesc = probe.missingViews.joinToString(",")
            trace(
                TAG,
                "decision=$decision aweme=${awemeIdOf(provider)} provider=${provider.javaClass.name} " +
                    "root=${rootView.javaClass.name}@${System.identityHashCode(rootView)} " +
                    "container=$containerDesc missing=[$missingDesc] host=${hostVersionName()}",
            )
            if (skip) {
                setResult(false)
                skipped++
                logSkip(probe)
            } else {
                allowed++
            }
        }.onFailure { XplerLog.e(it) }
    }

    private fun resolveGuard(enumClass: Class<*>) {
        runCatching {
            val enumValue = enumClass.getDeclaredField(AIGC_FIELD).apply { isAccessible = true }.get(null)
                ?: error("AIGC field is null")
            val app = hostApplication() ?: error("host application unavailable")
            val resolvedContainer = resolveId(app, AdFeedAigcLayoutGuard.CONTAINER_NAME)
            check(resolvedContainer != 0) { "missing container id: ${AdFeedAigcLayoutGuard.CONTAINER_NAME}" }
            val viewIds = LinkedHashMap<String, Int>()
            for (name in AdFeedAigcLayoutGuard.REQUIRED_VIEW_NAMES) {
                val id = resolveId(app, name)
                check(id != 0) { "missing view id: $name" }
                viewIds[name] = id
            }
            aigcEnum = enumValue
            containerId = resolvedContainer
            requiredViewIds = viewIds
            guardReady = true
            val idSummary = "w5=0x" + containerId.toString(16) + " views=" + requiredViewIds.entries.joinToString(",") { it.key + "=0x" + it.value.toString(16) }
            trace(TAG, "resolved ids via resources $idSummary")
        }.onFailure { error ->
            aigcEnum = null
            containerId = 0
            requiredViewIds = emptyMap()
            guardReady = false
            trace(
                TAG,
                "WARN guard disabled (fail-open): ${error.javaClass.simpleName}: ${error.message} host=${hostVersionName()}",
            )
        }
    }

    /** 通过宿主资源表实际 entry 名解析 ID；解析失败返回 0，由上层 fail-open。 */
    private fun resolveId(app: android.app.Application, name: String): Int = runCatching {
        app.resources.getIdentifier(name, "id", app.packageName)
    }.getOrDefault(0)

    private fun hostApplication(): android.app.Application? = runCatching {
        val activityThread = Class.forName("android.app.ActivityThread")
        activityThread.getMethod("currentApplication").invoke(null) as? android.app.Application
    }.getOrNull()

    private fun awemeIdOf(provider: Any): String = runCatching {
        val aweme = provider.javaClass.getMethod("getAweme").invoke(provider) ?: return@runCatching "?"
        val field = aweme.javaClass.getField("aid")
        field.get(aweme)?.toString() ?: "?"
    }.getOrDefault("?")

    private fun rootViewOf(provider: Any): View? = runCatching {
        val method = provider.javaClass.getMethod("getRootView")
        method.invoke(provider) as? View
    }.getOrNull()

    private fun probe(rootView: View): AdFeedAigcLayoutGuard.LayoutProbe {
        val container = rootView.findViewById<View>(containerId)
            ?: return AdFeedAigcLayoutGuard.LayoutProbe(containerPresent = false, missingViews = emptyList())
        val missing = requiredViewIds.entries
            .filter { container.findViewById<View>(it.value) == null }
            .map { it.key }
        return AdFeedAigcLayoutGuard.LayoutProbe(containerPresent = true, missingViews = missing)
    }

    private fun logSkip(probe: AdFeedAigcLayoutGuard.LayoutProbe) {
        val now = System.currentTimeMillis()
        if (skipped != 1 && now - lastLogAt < 1000L) return
        lastLogAt = now
        val reason = if (!probe.containerPresent) {
            "container ${AdFeedAigcLayoutGuard.CONTAINER_NAME} missing"
        } else {
            "missing views=${probe.missingViews.joinToString(",")}"
        }
        trace(TAG, "WARN skipped incompatible AIGC component 第${skipped}次 host=${hostVersionName()} $reason")
    }

    private fun trace(tag: String, message: String) {
        KLogCat.tagI(tag, message)
        AigcDiagnosticTrace.add(tag, message)
    }

    private fun hostVersionName(): String = runCatching {
        hostApplication()?.let { KAppUtils.getVersionName(it) } ?: "?"
    }.getOrDefault("?")
}