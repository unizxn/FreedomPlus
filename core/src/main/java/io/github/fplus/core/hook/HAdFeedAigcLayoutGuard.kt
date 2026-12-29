package io.github.fplus.core.hook

import android.view.View
import com.freegang.ktutils.app.KAppUtils
import com.freegang.ktutils.log.KLogCat
import io.github.fplus.core.base.BaseHook
import io.github.fplus.core.hook.logic.AdFeedAigcLayoutGuard
import io.github.fplus.core.hook.logic.AigcDiagnosticTrace
import io.github.fplus.core.hook.logic.AigcProbeTools
import io.github.xpler.core.XplerLog
import io.github.xpler.core.entity.NoneHook
import io.github.xpler.core.hookBlockRunning
import io.github.xpler.core.proxy.MethodParam

/**
 * 【AIGC 组件加载前布局检查】
 *
 * 41.5.0（41509900）反编译：AIGC 组件按广告数据被选中，但转发布局缺少容器 wj 或
 * omm/4tm/6v=/ogv/4jk/gz3 等必需子 View，绑定（onBind LJJI）后会抛 NPE。
 * 这里在 AdFeedComponentEnum.LIZ(provider) 进入缓存判定前检查 provider.getRootView()：
 * 布局缺容器/必需子 View 时仅把 AIGC 枚举判定短路为 false，不创建/绑定 AIGC 组件，
 * 其它组件与 ViewHolder 绑定流程继续。
 * @OnBefore 在 C0TgP.LIZ 之前执行，避免按 Aweme 缓存布局相关结果。
 */
class HAdFeedAigcLayoutGuard : BaseHook() {
    companion object {
        private const val TAG = "HAdFeedAigcLayoutGuard"
        private const val ENUM_CLASS = "com.ss.android.ugc.aweme.commercialize.feed.AdFeedComponentEnum"
        private const val AIGC_FIELD = "AIGC"
    }

    private data class GuardState(
        val aigcEnum: Any,
        val containerId: Int,
        val requiredViewIds: Map<String, Int>,
    )

    /**
     * 不能在被父类构造器回调的 setTargetClass/onInit 中直接写字典型成员：
     * HookEntity 在父类 init 里调用 setTargetClass，父类构造返回后 Kotlin 属性初始化器
     * 会把 requiredViewIds 等重新赋成 emptyMap()。用 lateinit 数据类保存解析结果，
     * 赋值发生在父类构造期间也能保留到后续 hook 回调。
     */
    private lateinit var guardState: GuardState
    private var skipped = 0
    private var allowed = 0
    private var lastLogAt = 0L
    private var disabledLogged = false
    private var firstCallbackLogged = false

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
        if (::guardState.isInitialized) {
            val state = guardState
            trace(
                TAG,
                "guard ready pid=${android.os.Process.myPid()} process=${AigcProbeTools.processName()} host=${hostVersionName()} container=0x${state.containerId.toString(16)} views=${state.requiredViewIds.size} " +
                    state.requiredViewIds.entries.joinToString(" ") { "${it.key}=0x${it.value.toString(16)}" },
            )
        }
    }

    @OnBefore("LIZ")
    fun onComponentSelectBefore(params: MethodParam) {
        hookBlockRunning(params) {
            if (!::guardState.isInitialized) {
                if (!disabledLogged) {
                    disabledLogged = true
                    trace(TAG, "WARN guard not ready, allow without check host=${hostVersionName()}")
                }
                return
            }
            val state = guardState
            if (params.thisObject !== state.aigcEnum) return
            if (!firstCallbackLogged) {
                firstCallbackLogged = true
                trace(TAG, "selfcheck guardState views=${state.requiredViewIds.size} keys=${state.requiredViewIds.keys.joinToString(",")}")
            }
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
            val probe = probe(state, rootView)
            val skip = AdFeedAigcLayoutGuard.shouldSkip(probe)
            val decision = if (skip) "skip" else "allow"
            val container = rootView.findViewById<View>(state.containerId)
            val llzMethod = AigcProbeTools.resolveLlzMethod(rootView.javaClass.classLoader)
            val eventType = AigcProbeTools.noArgResult(provider, "getEventType")
            val pageType = AigcProbeTools.noArgResult(provider, "getPageType")
            trace(
                TAG,
                "decision=$decision aweme=${awemeIdOf(provider)} provider=${provider.javaClass.name}@${System.identityHashCode(provider)} " +
                    "eventType=$eventType pageType=$pageType root=${rootView.javaClass.name}@${System.identityHashCode(rootView)} " +
                    "stack=${AigcProbeTools.callStack()} host=${hostVersionName()}",
            )
            trace(
                TAG,
                "layout " + AigcProbeTools.describeView(AdFeedAigcLayoutGuard.CONTAINER_NAME, container) +
                    " llzContainer=" + AigcProbeTools.llzLookup(llzMethod, rootView, state.containerId),
            )
            for ((name, id) in state.requiredViewIds) {
                val child = container?.findViewById<View>(id)
                val rootFind = runCatching { rootView.findViewById<View>(id) != null }.getOrDefault(false)
                trace(
                    TAG,
                    "view name=$name id=0x${id.toString(16)} " + AigcProbeTools.describeView(name, child) +
                        " rootFind=$rootFind llz=" + AigcProbeTools.llzLookup(llzMethod, container, id),
                )
            }
            trace(TAG, "decision-summary missing=[${probe.missingViews.joinToString(",")}] skipped=$skipped allowed=$allowed host=${hostVersionName()}")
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
            guardState = GuardState(enumValue, resolvedContainer, viewIds)
            val idSummary = "${AdFeedAigcLayoutGuard.CONTAINER_NAME}=0x" + resolvedContainer.toString(16) + " views=" + viewIds.entries.joinToString(",") { it.key + "=0x" + it.value.toString(16) }
            trace(TAG, "resolved ids via resources $idSummary")
        }.onFailure { error ->
            trace(
                TAG,
                "WARN guard disabled (fail-open): ${error.javaClass.simpleName}: ${error.message} host=${hostVersionName()}",
            )
        }
    }

    /** 通过宿主资源表实际 entry 名解析 ID，失败时用 41.5.0 实测 ID 兜底；仍失败返回 0，由上层 fail-open。 */
    private fun resolveId(app: android.app.Application, name: String): Int {
        val resolved = runCatching {
            app.resources.getIdentifier(name, "id", app.packageName)
        }.getOrDefault(0)
        if (resolved != 0) return resolved
        return AdFeedAigcLayoutGuard.FALLBACK_IDS[name] ?: 0
    }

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

    private fun probe(state: GuardState, rootView: View): AdFeedAigcLayoutGuard.LayoutProbe {
        val container = rootView.findViewById<View>(state.containerId)
            ?: return AdFeedAigcLayoutGuard.LayoutProbe(containerPresent = false, missingViews = emptyList())
        val missing = state.requiredViewIds.entries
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
        runCatching { KLogCat.tagI(tag, message) }
        runCatching { AigcDiagnosticTrace.add(tag, message) }
    }

    private fun hostVersionName(): String = runCatching {
        hostApplication()?.let { KAppUtils.getVersionName(it) } ?: "?"
    }.getOrDefault("?")
}