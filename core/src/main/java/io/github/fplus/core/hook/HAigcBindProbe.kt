package io.github.fplus.core.hook

import android.view.View
import com.freegang.ktutils.log.KLogCat
import io.github.fplus.core.base.BaseHook
import io.github.fplus.core.hook.logic.AdFeedAigcLayoutGuard
import io.github.fplus.core.hook.logic.AigcDiagnosticTrace
import io.github.xpler.core.XplerLog
import io.github.xpler.core.entity.NoneHook
import io.github.xpler.core.proxy.MethodParam

/**
 * 临时诊断探针：不吞异常、不改变 LJJII 行为，仅记录 bind 前后的组件/视图状态。
 */
class HAigcBindProbe : BaseHook() {
    companion object {
        private const val TAG = "HAigcBindProbe"
        private const val AIGC_CLASS = "com.ss.android.ugc.aweme.ad.feed.aigc.AdFeedAigcComponent"
        private const val PROVIDER_FIELD = "a"
    }

    private data class IdConfig(
        val containerId: Int,
        val requiredViewIds: Map<String, Int>,
    )

    /** 同样避开父类构造期间字段被属性初始化器覆盖的问题。 */
    private lateinit var idConfig: IdConfig

    override fun setTargetClass(): Class<*> {
        val clazz = findClass(AIGC_CLASS)
        if (clazz == NoneHook::class.java) {
            trace(TAG, "WARN target not found host=${hostVersionName()}")
            return clazz
        }
        resolveIds()
        return clazz
    }

    override fun onInit() {
        trace(TAG, "probe ready idsReady=${::idConfig.isInitialized} ${idSummary()}")
    }

    @OnBefore("LJJII")
    fun onBindBefore(params: MethodParam) {
        runCatching {
            val component = params.thisObject
            val rootView = rootViewOfComponent(component)
            val container = componentContainerOf(component)
            val containerDesc = if (container != null) container.javaClass.name + "@" + System.identityHashCode(container) else "null/err"
            trace(
                TAG,
                "LJJII BEFORE component=${component?.javaClass?.name}@${System.identityHashCode(component)} " +
                    "componentContainer=$containerDesc " + describe(rootView),
            )
        }.onFailure { XplerLog.e(it) }
    }

    @OnAfter("LJJII")
    fun onBindAfter(params: MethodParam) {
        runCatching {
            val throwable = params.throwable ?: return
            val component = params.thisObject
            val rootView = rootViewOfComponent(component)
            val stack = throwable.stackTrace.take(10).joinToString(" <- ") { "${it.className}.${it.methodName}" }
            trace(
                TAG,
                "LJJII AFTER throwable=${throwable.javaClass.name} message=${throwable.message} stack=$stack " +
                    describe(rootView),
            )
        }.onFailure { XplerLog.e(it) }
    }

    private fun resolveIds() {
        runCatching {
            val app = hostApplication() ?: error("host application unavailable")
            val container = app.resources.getIdentifier(AdFeedAigcLayoutGuard.CONTAINER_NAME, "id", app.packageName)
            check(container != 0) { "missing container id: ${AdFeedAigcLayoutGuard.CONTAINER_NAME}" }
            val ids = LinkedHashMap<String, Int>()
            for (name in AdFeedAigcLayoutGuard.REQUIRED_VIEW_NAMES) {
                val id = app.resources.getIdentifier(name, "id", app.packageName)
                check(id != 0) { "missing view id: $name" }
                ids[name] = id
            }
            idConfig = IdConfig(container, ids)
        }.onFailure {
            trace(TAG, "WARN probe ids disabled: ${it.javaClass.simpleName}: ${it.message} host=${hostVersionName()}")
        }
    }

    private fun rootViewOfComponent(component: Any?): View? {
        component ?: return null
        return runCatching {
            var clazz: Class<*>? = component.javaClass
            var field: java.lang.reflect.Field? = null
            while (clazz != null && clazz != Any::class.java && field == null) {
                field = clazz.declaredFields.firstOrNull { it.name == PROVIDER_FIELD }
                clazz = clazz.superclass
            }
            val provider = field?.apply { isAccessible = true }?.get(component) ?: return@runCatching null
            val method = provider.javaClass.getMethod("getRootView")
            method.invoke(provider) as? View
        }.getOrNull()
    }

    private fun componentContainerOf(component: Any?): View? = runCatching {
        component ?: return@runCatching null
        val method = component.javaClass.getMethod("LJJJLIIL")
        method.invoke(component) as? View
    }.onFailure {
        trace(TAG, "component container lookup failed: ${it.javaClass.simpleName}: ${it.message}")
    }.getOrNull()

    private fun describe(rootView: View?): String {
        if (rootView == null) return "rootView=null"
        val base = "root=${rootView.javaClass.name}@${System.identityHashCode(rootView)}"
        if (!::idConfig.isInitialized) return "$base idsReady=false"
        val config = idConfig
        val container = rootView.findViewById<View>(config.containerId)
        val containerDesc = if (container == null) "container=missing" else "container=found@${System.identityHashCode(container)}"
        val present = if (container == null) emptyList() else config.requiredViewIds.entries
            .filter { container.findViewById<View>(it.value) != null }
            .map { it.key }
        val missing = if (container == null) AdFeedAigcLayoutGuard.REQUIRED_VIEW_NAMES.toList() else config.requiredViewIds.entries
            .filter { container.findViewById<View>(it.value) == null }
            .map { it.key }
        return "$base $containerDesc present=[${present.joinToString(",")}] missing=[${missing.joinToString(",")}]"
    }

    private fun idSummary(): String = if (!::idConfig.isInitialized) "ids=uninitialized" else {
        val config = idConfig
        "w5=0x" + config.containerId.toString(16) + " " +
            config.requiredViewIds.entries.joinToString(" ") { it.key + "=0x" + it.value.toString(16) }
    }

    private fun hostApplication(): android.app.Application? = runCatching {
        val activityThread = Class.forName("android.app.ActivityThread")
        activityThread.getMethod("currentApplication").invoke(null) as? android.app.Application
    }.getOrNull()

    private fun trace(tag: String, message: String) {
        KLogCat.tagI(tag, message)
        AigcDiagnosticTrace.add(tag, message)
    }

    private fun hostVersionName(): String = runCatching {
        hostApplication()?.let { com.freegang.ktutils.app.KAppUtils.getVersionName(it) } ?: "?"
    }.getOrDefault("?")
}