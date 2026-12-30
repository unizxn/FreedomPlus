package io.github.fplus.core.hook

import android.os.Process
import android.view.View
import com.freegang.ktutils.app.KAppUtils
import com.freegang.ktutils.log.KLogCat
import io.github.fplus.core.base.BaseHook
import io.github.fplus.core.helper.RuntimeLeakMetrics
import io.github.fplus.core.hook.logic.AdFeedAigcLayoutGuard
import io.github.fplus.core.hook.logic.AigcDiagnosticTrace
import io.github.fplus.core.hook.logic.AigcProbeTools
import io.github.xpler.core.XplerLog
import io.github.xpler.core.entity.NoneHook
import io.github.xpler.core.proxy.MethodParam
import java.util.WeakHashMap

/** 临时诊断探针：不吞异常、不改变 LJJI（41.5.0 onBind）行为，记录 bind/lifecycle 全量现场。 */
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

    private lateinit var idConfig: IdConfig
    private val bindCounts = WeakHashMap<Any, Int>()
    private var firstCallbackLogged = false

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
        trace(
            TAG,
            "probe ready pid=${Process.myPid()} process=${AigcProbeTools.processName()} idsReady=${::idConfig.isInitialized} " +
                "${idSummary()} host=${hostVersionName()}",
        )
    }

    @OnBefore("LJJI")
    fun onBindBefore(params: MethodParam) {
        runCatching {
            val component = params.thisObject
            val bindIndex = if (component == null) 0 else synchronized(bindCounts) {
                val next = (bindCounts[component] ?: 0) + 1
                bindCounts[component] = next
                RuntimeLeakMetrics.aigcBindCountsSize = bindCounts.size
                next
            }
            if (!firstCallbackLogged) {
                firstCallbackLogged = true
                val count = if (::idConfig.isInitialized) idConfig.requiredViewIds.size else -1
                val keys = if (::idConfig.isInitialized) idConfig.requiredViewIds.keys.joinToString(",") else ""
                trace(TAG, "selfcheck idConfig=$count keys=$keys")
            }
            val provider = providerOf(component)
            val rootView = rootViewOfProvider(provider)
            trace(
                TAG,
                "LJJI BEFORE bind#$bindIndex component=${component?.javaClass?.name}@${hash(component)} " +
                    "provider=${provider?.javaClass?.name}@${hash(provider)} root=${rootView?.javaClass?.name}@${hash(rootView)} " +
                    "stack=${AigcProbeTools.callStack()}",
            )
            trace(TAG, "componentFields " + AigcProbeTools.fieldSummary("component", component))
            trace(TAG, "providerFields " + AigcProbeTools.fieldSummary("provider", provider))
            logProviderDetails(provider)
            logSnapshot(component, provider, rootView, "BEFORE#$bindIndex")
        }.onFailure { XplerLog.e(it) }
    }

    @OnAfter("LJJI")
    fun onBindAfter(params: MethodParam) {
        runCatching {
            val throwable = params.throwable ?: return
            val component = params.thisObject
            val provider = providerOf(component)
            val rootView = rootViewOfProvider(provider)
            val cause = throwable.cause
            val suppressed = throwable.suppressed?.joinToString(",") { it.javaClass.name + ":" + it.message } ?: ""
            trace(
                TAG,
                "LJJI AFTER throwable=${throwable.javaClass.name} message=${throwable.message} " +
                    "cause=${cause?.javaClass?.name}:${cause?.message} suppressed=[$suppressed] " +
                    "root=${rootView?.javaClass?.name}@${hash(rootView)}",
            )
            trace(TAG, "LJJI STACK " + throwable.stackTraceToString())
            logSnapshot(component, provider, rootView, "AFTER")
        }.onFailure { XplerLog.e(it) }
    }

    @OnBefore("LJJIJL")
    fun onSelectBefore(params: MethodParam) {
        lifecycleLog("SELECT BEFORE", params)
    }

    @OnAfter("LJJIJL")
    fun onSelectAfter(params: MethodParam) {
        lifecycleLog("SELECT AFTER", params)
    }

    @OnBefore("LJJIJIL")
    fun onUnbindBefore(params: MethodParam) {
        lifecycleLog("LJJIJIL BEFORE", params)
    }

    @OnAfter("LJJIJIL")
    fun onUnbindAfter(params: MethodParam) {
        lifecycleLog("LJJIJIL AFTER", params)
        synchronized(bindCounts) {
            bindCounts.remove(params.thisObject)
            RuntimeLeakMetrics.aigcBindCountsSize = bindCounts.size
        }
    }

    private fun lifecycleLog(event: String, params: MethodParam) {
        runCatching {
            val component = params.thisObject
            val provider = providerOf(component)
            val rootView = rootViewOfProvider(provider)
            val (cc, status) = containerLookup(component)
            val t = params.throwable
            val throwableDesc = if (t == null) "none" else t.javaClass.name + ":" + t.message
            trace(
                TAG,
                "$event component=${component?.javaClass?.name}@${hash(component)} aweme=${awemeIdOf(provider)} " +
                    "root=${rootView?.javaClass?.name}@${hash(rootView)} cc=${AigcProbeTools.describeView("cc", cc)} " +
                    "status=$status throwable=$throwableDesc stack=${AigcProbeTools.callStack(6)}",
            )
        }.onFailure { XplerLog.e(it) }
    }

    private fun logProviderDetails(provider: Any?) {
        if (provider == null) {
            trace(TAG, "provider=null")
            return
        }
        val dataProvider = AigcProbeTools.findFieldValue(provider, "LIZ")
        val core = AigcProbeTools.findFieldValue(provider, "LIZIZ")
        trace(TAG, "dataProviderFields " + AigcProbeTools.fieldSummary("dataProvider", dataProvider, 20))
        trace(TAG, "coreFields " + AigcProbeTools.fieldSummary("core", core, 24))
        trace(TAG, "coreComponents=" + AigcProbeTools.mapSummary(AigcProbeTools.findFieldValue(core, "LIZLLL")))
        trace(TAG, "coreFlags=" + AigcProbeTools.mapSummary(AigcProbeTools.findFieldValue(core, "LJ")))
        val outer = AigcProbeTools.findOuterObject(dataProvider, "CommerceVideoDelegate")
        if (outer != null) {
            val holder = AigcProbeTools.findFieldValue(outer, "LIZ")
            val aweme = AigcProbeTools.findFieldValue(outer, "LJ")
            val rootView = AigcProbeTools.findFieldValue(outer, "LJIJJLI")
            val core2 = AigcProbeTools.findFieldValue(outer, "LJIIIZ")
            trace(
                TAG,
                "delegateKey holder=${holder?.javaClass?.name}@${hash(holder)} aweme=${awemeId(aweme)} " +
                    "root=${(rootView as? View)?.javaClass?.name}@${hash(rootView)} core=${core2?.javaClass?.name}@${hash(core2)}",
            )
            trace(TAG, "delegateFields " + AigcProbeTools.fieldSummary("delegate", outer, 40))
        }
    }

    private fun logSnapshot(component: Any?, provider: Any?, rootView: View?, phase: String) {
        val data = dataObjects(provider)
        trace(TAG, "snapshot[$phase] data $data")
        if (!::idConfig.isInitialized) {
            trace(TAG, "snapshot[$phase] ids=uninitialized root=${AigcProbeTools.describeView("root", rootView)}")
            return
        }
        val config = idConfig
        val (compContainer, containerStatus) = containerLookup(component)
        val rootW5 = rootView?.let { runCatching { it.findViewById<View>(config.containerId) }.getOrNull() }
        val effectiveContainer = compContainer ?: rootW5
        val llzMethod = rootView?.let { AigcProbeTools.resolveLlzMethod(it.javaClass.classLoader) }
        trace(
            TAG,
            "snapshot[$phase] container componentContainer=${AigcProbeTools.describeView("cc", compContainer)} " +
                "status=$containerStatus rootContainer=${AigcProbeTools.describeView(AdFeedAigcLayoutGuard.CONTAINER_NAME, rootW5)} " +
                "same=${compContainer === rootW5} llzW5=${AigcProbeTools.llzLookup(llzMethod, rootView, config.containerId)} " +
                AigcProbeTools.childSummary(effectiveContainer),
        )
        for ((name, id) in config.requiredViewIds) {
            val direct = effectiveContainer?.let { runCatching { it.findViewById<View>(id) }.getOrNull() }
            val rootDirect = rootView?.let { runCatching { it.findViewById<View>(id) }.getOrNull() }
            val llz = AigcProbeTools.llzLookup(llzMethod, effectiveContainer, id)
            trace(
                TAG,
                "snapshot[$phase] view $name id=0x${id.toString(16)} direct=${AigcProbeTools.describeView(name, direct)} " +
                    "rootFind=${AigcProbeTools.describeView("root", rootDirect)} llz=$llz",
            )
        }
    }

    private fun dataObjects(provider: Any?): String {
        if (provider == null) return "aweme=providerNull rawAd=null risk=null"
        val aweme = runCatching { provider.javaClass.getMethod("getAweme").invoke(provider) }.getOrNull()
        val awemeId = awemeId(aweme)
        val risk = AigcProbeTools.findFieldValue(aweme, "awemeRiskModel")
        val riskDesc = if (risk == null) "null" else risk.javaClass.name + "@" + hash(risk)
        val rawAd = runCatching {
            if (aweme == null) null else {
                val ext = Class.forName("com.ss.android.ugc.aweme.feed.model.AwemeRawAdExtensions", false, aweme.javaClass.classLoader)
                val method = ext.methods.firstOrNull { it.name == "getAwemeRawAd" && it.parameterTypes.size == 1 }
                method?.invoke(null, aweme)
            }
        }.getOrNull()
        val rawDesc = if (rawAd == null) "null" else rawAd.javaClass.simpleName + "@" + hash(rawAd)
        val u1 = if (rawAd == null) "?" else AigcProbeTools.noArgResult(rawAd, "U1")
        val hint = if (rawAd == null) "?" else AigcProbeTools.noArgResult(rawAd, "LJJJJI")
        val hintData = if (rawAd == null) "?" else AigcProbeTools.noArgResult(rawAd, "LJIJI")
        return "aweme=$awemeId rawAd=$rawDesc U1=$u1 LJJJJI=$hint LJIJI=$hintData risk=$riskDesc"
    }

    private fun resolveIds() {
        runCatching {
            val app = AigcProbeTools.hostApplication() ?: error("host application unavailable")
            val container = resolveId(app, AdFeedAigcLayoutGuard.CONTAINER_NAME)
            check(container != 0) { "missing container id: ${AdFeedAigcLayoutGuard.CONTAINER_NAME}" }
            val ids = LinkedHashMap<String, Int>()
            for (name in AdFeedAigcLayoutGuard.REQUIRED_VIEW_NAMES) {
                val id = resolveId(app, name)
                check(id != 0) { "missing view id: $name" }
                ids[name] = id
            }
            idConfig = IdConfig(container, ids)
        }.onFailure {
            trace(TAG, "WARN probe ids disabled: ${it.javaClass.simpleName}: ${it.message} host=${hostVersionName()}")
        }
    }

    private fun resolveId(app: android.app.Application, name: String): Int {
        val resolved = runCatching {
            app.resources.getIdentifier(name, "id", app.packageName)
        }.getOrDefault(0)
        if (resolved != 0) return resolved
        return AdFeedAigcLayoutGuard.FALLBACK_IDS[name] ?: 0
    }

    private fun providerOf(component: Any?): Any? = AigcProbeTools.findFieldValue(component, PROVIDER_FIELD)

    private fun rootViewOfProvider(provider: Any?): View? {
        provider ?: return null
        return runCatching {
            val method = provider.javaClass.getMethod("getRootView")
            method.invoke(provider) as? View
        }.getOrNull()
    }

    private fun containerLookup(component: Any?): Pair<View?, String> {
        if (component == null) return null to "component=null"
        return runCatching {
            val method = component.javaClass.getMethod("LJJJLZIJ")
            val view = method.invoke(component) as? View
            if (view == null) null to "null" else view to "ok"
        }.getOrElse { e ->
            null to ("ERR:" + e.javaClass.simpleName + ":" + (e.cause?.javaClass?.simpleName ?: "") + ":" + (e.cause?.message ?: e.message))
        }
    }

    private fun awemeIdOf(provider: Any?): String {
        if (provider == null) return "?"
        val aweme = runCatching { provider.javaClass.getMethod("getAweme").invoke(provider) }.getOrNull()
        return awemeId(aweme)
    }

    private fun awemeId(aweme: Any?): String {
        aweme ?: return "?"
        return runCatching { aweme.javaClass.getField("aid").get(aweme)?.toString() ?: "?" }.getOrDefault("?")
    }

    private fun idSummary(): String = if (!::idConfig.isInitialized) "ids=uninitialized" else {
        val config = idConfig
        AdFeedAigcLayoutGuard.CONTAINER_NAME + "=0x" + config.containerId.toString(16) + " " +
            config.requiredViewIds.entries.joinToString(" ") { it.key + "=0x" + it.value.toString(16) }
    }

    private fun hash(obj: Any?): Int = if (obj == null) 0 else System.identityHashCode(obj)

    private fun hostVersionName(): String = runCatching {
        AigcProbeTools.hostApplication()?.let { KAppUtils.getVersionName(it) } ?: "?"
    }.getOrDefault("?")

    private fun trace(tag: String, message: String) {
        runCatching { KLogCat.tagI(tag, message) }
        runCatching { AigcDiagnosticTrace.add(tag, message) }
    }
}