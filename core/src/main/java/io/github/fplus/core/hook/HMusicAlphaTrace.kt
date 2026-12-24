package io.github.fplus.core.hook

import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import io.github.fplus.core.base.BaseHook
import io.github.xpler.core.XplerLog
import io.github.xpler.core.entity.NoneHook
import io.github.xpler.core.hookBlockRunning
import io.github.xpler.core.hookClass
import io.github.xpler.core.lparam
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * 临时诊断分支专用：音乐盘半透明只读探针（严禁合入 main）。
 *
 * 只读取属性并打日志，绝不写 args/result，绝不修改任何 View 属性，绝不调用 view.animate()。
 */
class HMusicAlphaTrace : BaseHook() {

    private val noopLastAt = ConcurrentHashMap<String, Long>()
    private val hookedDrawableClasses = Collections.synchronizedSet(HashSet<String>())

    override fun setTargetClass(): Class<*> = NoneHook::class.java

    init {
        installViewHooks()
        MatTrace.drawableHookInstaller = { cls -> installDrawableAlphaHook(cls) }
        installDrawableAlphaHook(Drawable::class.java)
        XplerLog.d("[MAT] INIT View hooks installed t=" + SystemClock.uptimeMillis())
    }

    private fun installViewHooks() {
        runCatching {
            lparam.hookClass(View::class.java)
                .method("setAlpha", "float") {
                    onBefore {
                        hookBlockRunning(this) {
                            val view = thisObject as? View ?: return@hookBlockRunning
                            if (MatTrace.inHook.get() == true) return@hookBlockRunning
                            val newA = args[0] as? Float ?: return@hookBlockRunning
                            if (!MatTrace.isMusicRelated(view)) return@hookBlockRunning
                            val oldA = view.alpha
                            val key = MatTrace.h(view)
                            val nowMs = SystemClock.uptimeMillis()
                            val noop = oldA == newA
                            if (noop) {
                                val last = noopLastAt[key] ?: 0L
                                if (nowMs - last < 100L) return@hookBlockRunning
                                noopLastAt[key] = nowMs
                            }
                            MatTrace.inHook.set(true)
                            try {
                                val p = view.parent as? View
                                val pA = if (p != null) MatTrace.f(p.alpha) else "na"
                                XplerLog.d(
                                    "[MAT] VSET t=$nowMs noop=" + (if (noop) 1 else 0) +
                                        " byMod=${MatTrace.inModuleWrite.get() == true}" +
                                        " vH=$key tag=${MatTrace.tagOf(view)}" +
                                        " old=${MatTrace.f(oldA)} new=${MatTrace.f(newA)}" +
                                        " tA=${MatTrace.f(MatTrace.tA(view))} pH=${MatTrace.h(p)} pA=$pA" +
                                        " playing=${HPlayerController.isPlaying} rot=${MatTrace.f(view.rotation)}" +
                                        " stack=${MatTrace.callerStack(10, "android.view.View", "setAlpha")}"
                                )
                            } finally {
                                MatTrace.inHook.set(false)
                            }
                        }.onFailure { XplerLog.e(it) }
                    }
                }
                .method("setTransitionAlpha", "float") {
                    onBefore {
                        hookBlockRunning(this) {
                            val view = thisObject as? View ?: return@hookBlockRunning
                            if (MatTrace.inHook.get() == true) return@hookBlockRunning
                            if (!MatTrace.isMusicRelated(view)) return@hookBlockRunning
                            val newA = args[0] as? Float ?: return@hookBlockRunning
                            val oldA = MatTrace.tA(view)
                            if (oldA == newA) return@hookBlockRunning
                            MatTrace.inHook.set(true)
                            try {
                                XplerLog.d(
                                    "[MAT] TALPHA t=" + SystemClock.uptimeMillis() +
                                        " byMod=" + (MatTrace.inModuleWrite.get() == true) +
                                        " tag=" + MatTrace.tagOf(view) +
                                        " old=" + MatTrace.f(oldA) + " new=" + MatTrace.f(newA) +
                                        " stack=" + MatTrace.callerStack(8, "android.view.View", "setTransitionAlpha")
                                )
                            } finally {
                                MatTrace.inHook.set(false)
                            }
                        }.onFailure { XplerLog.e(it) }
                    }
                }
                .method("setLayerType", "int", "android.graphics.Paint") {
                    onBefore {
                        hookBlockRunning(this) {
                            val view = thisObject as? View ?: return@hookBlockRunning
                            if (MatTrace.inHook.get() == true) return@hookBlockRunning
                            if (!MatTrace.isMusicRelated(view)) return@hookBlockRunning
                            val newLt = args[0] as? Int ?: return@hookBlockRunning
                            val oldLt = view.layerType
                            if (oldLt == newLt) return@hookBlockRunning
                            MatTrace.inHook.set(true)
                            try {
                                XplerLog.d(
                                    "[MAT] LTYPE t=" + SystemClock.uptimeMillis() +
                                        " tag=" + MatTrace.tagOf(view) +
                                        " old=$oldLt new=$newLt" +
                                        " stack=" + MatTrace.callerStack(8, "android.view.View", "setLayerType")
                                )
                            } finally {
                                MatTrace.inHook.set(false)
                            }
                        }.onFailure { XplerLog.e(it) }
                    }
                }
        }.onFailure { XplerLog.e(it) }

        runCatching {
            lparam.hookClass(ImageView::class.java)
                .method("setImageAlpha", "int") {
                    onBefore {
                        hookBlockRunning(this) {
                            val view = thisObject as? ImageView ?: return@hookBlockRunning
                            if (MatTrace.inHook.get() == true) return@hookBlockRunning
                            if (!MatTrace.isMusicRelated(view)) return@hookBlockRunning
                            val newA = args[0] as? Int ?: return@hookBlockRunning
                            val oldA = view.imageAlpha
                            if (oldA == newA) return@hookBlockRunning
                            MatTrace.inHook.set(true)
                            try {
                                XplerLog.d(
                                    "[MAT] IMG_ALPHA t=" + SystemClock.uptimeMillis() +
                                        " byMod=" + (MatTrace.inModuleWrite.get() == true) +
                                        " tag=" + MatTrace.tagOf(view) +
                                        " old=$oldA new=$newA" +
                                        " stack=" + MatTrace.callerStack(8, "android.widget.ImageView", "setImageAlpha")
                                )
                            } finally {
                                MatTrace.inHook.set(false)
                            }
                        }.onFailure { XplerLog.e(it) }
                    }
                }
        }.onFailure { XplerLog.e(it) }
    }

    private fun installDrawableAlphaHook(cls: Class<*>) {
        val cn = cls.name ?: return
        if (!hookedDrawableClasses.add(cn)) return
        runCatching {
            lparam.hookClass(cls)
                .method("setAlpha", "int") {
                    onBefore {
                        hookBlockRunning(this) {
                            val d = thisObject as? Drawable ?: return@hookBlockRunning
                            if (MatTrace.inHook.get() == true) return@hookBlockRunning
                            if (!MatTrace.musicDrawables.containsKey(d)) return@hookBlockRunning
                            val newA = args[0] as? Int ?: return@hookBlockRunning
                            val oldA = runCatching { d.alpha }.getOrDefault(-1)
                            if (oldA == newA) return@hookBlockRunning
                            MatTrace.inHook.set(true)
                            try {
                                XplerLog.d(
                                    "[MAT] DSET t=" + SystemClock.uptimeMillis() +
                                        " cls=" + d.javaClass.name + " old=$oldA new=$newA" +
                                        " stack=" + MatTrace.callerStack(8, "", "")
                                )
                            } finally {
                                MatTrace.inHook.set(false)
                            }
                        }.onFailure { XplerLog.e(it) }
                    }
                }
        }
    }
}

internal object MatTrace {

    val inHook = ThreadLocal<Boolean>()
    val inModuleWrite = ThreadLocal<Boolean>()

    val musicDrawables: MutableMap<Drawable, Boolean> =
        Collections.synchronizedMap(WeakHashMap<Drawable, Boolean>())

    @Volatile
    var drawableHookInstaller: ((Class<*>) -> Unit)? = null

    private var id6wr: Int = -1
    private var idS97: Int = -1

    private val lastDrawableAlpha = IdentityHashMap<Drawable, Int>()

    fun f(v: Float): String = String.format(Locale.US, "%.3f", v)

    private fun optF(v: Float?): String {
        if (v == null) return "na"
        if (v.isNaN()) return "na"
        return f(v)
    }

    fun h(o: Any?): String = if (o == null) "0" else Integer.toHexString(System.identityHashCode(o))

    fun idName(v: View): String {
        if (v.id == View.NO_ID || v.id == 0) return "0"
        return runCatching { v.context.resources.getResourceEntryName(v.id) }.getOrNull()
            ?: ("0x" + Integer.toHexString(v.id))
    }

    fun tagOf(v: View): String {
        val simple = v.javaClass.simpleName
        val nm = if (simple.isNullOrEmpty()) v.javaClass.name else simple
        return nm + "#" + idName(v) + "@" + h(v)
    }

    fun tA(v: View): Float {
        if (Build.VERSION.SDK_INT >= 29) return runCatching { v.transitionAlpha }.getOrDefault(1f)
        return 1f
    }

    fun effAlpha(v: View): Float {
        var r = v.alpha * tA(v)
        var node = v.parent as? View
        var level = 0
        while (node != null && level < 14) {
            r *= node.alpha * tA(node)
            node = node.parent as? View
            level++
        }
        return r
    }

    private fun resolveIds(view: View) {
        if (id6wr != -1 && idS97 != -1) return
        runCatching {
            val res = view.context.resources
            val pkg = view.context.packageName
            if (id6wr == -1) id6wr = res.getIdentifier("6wr", "id", pkg)
            if (idS97 == -1) idS97 = res.getIdentifier("s97", "id", pkg)
        }
    }

    fun isMusicRelated(view: View): Boolean {
        runCatching { resolveIds(view) }
        var node: View? = view
        var level = 0
        while (node != null && level < 12) {
            val n: View = node ?: return false
            val cls = n.javaClass.name
            if (cls == "com.bytedance.highperformanceview.fps.FpsControlFrameLayout") return true
            if (cls.endsWith(".MusicCoverContainerLayout")) return true
            if (cls == "com.ss.android.ugc.aweme.feed.ui.FeedRightScaleView") return true
            if (id6wr > 0 && n.id == id6wr) return true
            if (idS97 > 0 && n.id == idS97) return true
            node = n.parent as? View
            level++
        }
        return false
    }

    private fun isNoise(e: StackTraceElement, selfNames: List<String>): Boolean {
        val c = e.className
        for (n in selfNames) {
            if (c == n || c.startsWith(n + "\$")) return true
        }
        if (c.startsWith("io.github.xpler.")) return true
        if (c.startsWith("de.robv.android.xposed.")) return true
        if (c.startsWith("org.lsposed.")) return true
        if (c.startsWith("org.lspatch.")) return true
        if (c.startsWith("org.npatch.")) return true
        if (c.startsWith("java.lang.reflect.")) return true
        if (c.startsWith("dalvik.system.")) return true
        if (c == "android.view.View" && (e.methodName == "setAlpha" || e.methodName == "setTransitionAlpha" || e.methodName == "setLayerType")) return true
        if (c == "android.widget.ImageView" && e.methodName == "setImageAlpha") return true
        if (e.methodName == "setAlpha" && c.startsWith("android.graphics.drawable.")) return true
        return false
    }

    fun callerStack(limit: Int, anchorCls: String, anchorMethod: String): String {
        val selfNames = listOf(HMusicAlphaTrace::class.java.name, MatTrace::class.java.name)
        val raw = Throwable().stackTrace
        val base: List<StackTraceElement> = if (anchorCls.isNotEmpty()) {
            val idx = raw.indexOfFirst { it.className == anchorCls && it.methodName == anchorMethod }
            if (idx >= 0) raw.drop(idx + 1) else raw.toList()
        } else {
            raw.toList()
        }
        return base.filter { !isNoise(it, selfNames) }
            .take(limit)
            .joinToString(" <- ") { it.className + "#" + it.methodName }
    }

    private fun findFieldInHierarchy(cls: Class<*>, name: String): java.lang.reflect.Field? {
        var c: Class<*>? = cls
        var level = 0
        while (c != null && level < 6) {
            val k = c
            val f = runCatching { k.getDeclaredField(name) }.getOrNull()
            if (f != null) return f
            c = k.superclass
            level++
        }
        return null
    }

    private fun renderNodeAlpha(v: View): Float {
        return runCatching {
            val f = View::class.java.getDeclaredField("mRenderNode")
            f.isAccessible = true
            val rn = f.get(v) ?: return Float.NaN
            val m = rn.javaClass.getMethod("getAlpha")
            (m.invoke(rn) as? Float) ?: Float.NaN
        }.getOrDefault(Float.NaN)
    }

    private fun screenPos(v: View): String {
        return runCatching {
            val arr = IntArray(2)
            v.getLocationOnScreen(arr)
            arr[0].toString() + "," + arr[1]
        }.getOrDefault("na")
    }

    private fun trackDrawable(d: Drawable) {
        musicDrawables[d] = true
        drawableHookInstaller?.invoke(d.javaClass)
    }

    private fun checkDrawableAlpha(d: Drawable?, ownerTag: String) {
        if (d == null) return
        trackDrawable(d)
        val a = runCatching { d.alpha }.getOrDefault(-1)
        val prev: Int? = synchronized(lastDrawableAlpha) {
            val p = lastDrawableAlpha[d]
            lastDrawableAlpha[d] = a
            p
        }
        if (prev != null && prev != a) {
            XplerLog.d("[MAT] DRAW_ALPHA_CHG dH=${h(d)} cls=${d.javaClass.name} old=$prev new=$a owner=$ownerTag")
        }
    }

    fun snapshot(label: String, start: View?, rootView: View) {
        runCatching {
            val stTag = if (start != null) tagOf(start) else "null"
            XplerLog.d("[MAT] SNAP_HDR label=$label t=${SystemClock.uptimeMillis()} start=$stTag")
            if (start != null) {
                val stack = java.util.ArrayDeque<Pair<String, View>>()
                stack.addLast(Pair("0", start))
                var guard = 0
                while (!stack.isEmpty() && guard < 400) {
                    guard++
                    val pair = stack.removeLast()
                    val path = pair.first
                    val v = pair.second
                    runCatching {
                        val vis = when (v.visibility) {
                            View.VISIBLE -> "V"
                            View.INVISIBLE -> "I"
                            View.GONE -> "G"
                            else -> "?"
                        }
                        val animStr = v.animation?.javaClass?.simpleName ?: "none"
                        val extra = StringBuilder()
                        val iv = v as? ImageView
                        if (iv != null) {
                            val d = iv.drawable
                            extra.append(" imgA=").append(iv.imageAlpha)
                            if (d != null) {
                                extra.append(" dA=").append(d.alpha).append(" dCls=").append(d.javaClass.simpleName)
                                trackDrawable(d)
                                checkDrawableAlpha(d, tagOf(v))
                            } else {
                                extra.append(" dA=na dCls=none")
                            }
                        }
                        val bg = v.background
                        if (bg != null) {
                            extra.append(" bgA=").append(bg.alpha).append(" bgCls=").append(bg.javaClass.simpleName)
                            trackDrawable(bg)
                            checkDrawableAlpha(bg, tagOf(v) + ":bg")
                        }
                        val bpField = findFieldInHierarchy(v.javaClass, "mBitmapPaint")
                        if (bpField != null) {
                            bpField.isAccessible = true
                            val p = bpField.get(v) as? Paint
                            if (p != null) extra.append(" bpA=").append(p.alpha)
                        }
                        XplerLog.d(
                            "[MAT] N " + path + " " + tagOf(v) + " vis=" + vis +
                                " a=" + f(v.alpha) + " ta=" + f(tA(v)) + " effA=" + f(effAlpha(v)) +
                                " rna=" + optF(renderNodeAlpha(v)) + " lt=" + v.layerType +
                                " ov=" + v.hasOverlappingRendering() + " rot=" + f(v.rotation) +
                                " wh=" + v.width + "x" + v.height + " anim=" + animStr +
                                " pos=" + screenPos(v) + extra.toString()
                        )
                    }
                    if (v is ViewGroup) {
                        for (i in v.childCount - 1 downTo 0) {
                            val ch = v.getChildAt(i)
                            if (ch != null) stack.addLast(Pair("$path.$i", ch))
                        }
                    }
                }
            }
            synchronized(lastDrawableAlpha) {
                if (lastDrawableAlpha.size > 600) lastDrawableAlpha.clear()
            }

            if (start != null) {
                val sb = StringBuilder()
                var node: View? = start.parent as? View
                var lv = 0
                while (node != null && lv < 10) {
                    val n: View = node ?: return@runCatching
                    if (sb.isNotEmpty()) sb.append(" < ")
                    sb.append(tagOf(n)).append("(a=").append(f(n.alpha)).append(",ta=").append(f(tA(n))).append(")")
                    node = n.parent as? View
                    lv++
                }
                XplerLog.d("[MAT] ANC_UP " + sb.toString())
            }

            val st = java.util.ArrayDeque<View>()
            st.addLast(rootView)
            var g2 = 0
            while (!st.isEmpty() && g2 < 6000) {
                g2++
                val cur = st.removeLast()
                if (cur.javaClass.name.endsWith(".MusicCoverContainerLayout")) {
                    XplerLog.d(
                        "[MAT] MC_INST " + tagOf(cur) + " attached=" + cur.isAttachedToWindow +
                            " vis=" + cur.visibility + " effA=" + f(effAlpha(cur)) +
                            " a=" + f(cur.alpha) + " rot=" + f(cur.rotation) +
                            " xy=" + screenPos(cur) + " wh=" + cur.width + "x" + cur.height
                    )
                }
                if (cur is ViewGroup) {
                    for (i in cur.childCount - 1 downTo 0) {
                        val ch = cur.getChildAt(i)
                        if (ch != null) st.addLast(ch)
                    }
                }
            }
            runCatching { hitTestAndOverlays(start, rootView) }
        }
    }

    private fun isUnderView(v: View, anc: View?): Boolean {
        if (anc == null) return false
        var p: View? = v
        var lv = 0
        while (p != null && lv < 20) {
            if (p === anc) return true
            p = p.parent as? View
            lv++
        }
        return false
    }

    private fun hitTestAndOverlays(start: View?, rootView: View) {
        var ccx = 1101
        var ccy = 2385
        if (start != null) {
            runCatching {
                val a = IntArray(2)
                start.getLocationOnScreen(a)
                ccx = a[0] + start.width / 2
                ccy = a[1] + start.height / 2
            }
        }
        val stack = java.util.ArrayDeque<View>()
        stack.addLast(rootView)
        var guard = 0
        var seq = 0
        var hits = 0
        while (!stack.isEmpty() && guard < 8000 && hits < 160) {
            guard++
            val v = stack.removeLast()
            val r = Rect()
            val okRect = runCatching { v.getGlobalVisibleRect(r) }.getOrDefault(false)
            val rw = r.width()
            val rh = r.height()
            if (okRect && rw > 0 && rh > 0) {
                val hit1 = !(r.right < ccx - 16 || r.left > ccx + 16 || r.bottom < ccy - 16 || r.top > ccy + 16)
                val hit2 = !(r.right < 1101 - 16 || r.left > 1101 + 16 || r.bottom < 2385 - 16 || r.top > 2385 + 16)
                val midX = (r.left + r.right) / 2
                val midY = (r.top + r.bottom) / 2
                val near = (Math.abs(midX - ccx) < 240 && Math.abs(midY - ccy) < 240) ||
                    (Math.abs(midX - 1101) < 240 && Math.abs(midY - 2385) < 240)
                if (hit1 || hit2 || (near && v is ImageView)) {
                    hits++
                    seq++
                    runCatching {
                        val d = if (v is ImageView) v.drawable else null
                        val fg = v.foreground
                        val bg = v.background
                        val dInfo = (if (d != null) " d=" + d.javaClass.simpleName + ":" + d.alpha else "") +
                            (if (fg != null) " fg=" + fg.javaClass.simpleName + ":" + fg.alpha else "") +
                            (if (bg != null) " bg=" + bg.javaClass.simpleName + ":" + bg.alpha else "")
                        val kind = if (hit1 || hit2) "CENTER" else "NEAR"
                        XplerLog.d(
                            "[MAT] HIT seq=" + seq + " kind=" + kind +
                                " " + tagOf(v) + " cls=" + v.javaClass.name +
                                " shown=" + v.isShown + " vis=" + v.visibility +
                                " a=" + f(v.alpha) + " effA=" + f(effAlpha(v)) +
                                " z=" + f(v.z) + " lt=" + v.layerType +
                                " inStart=" + isUnderView(v, start) +
                                " r=" + r.left + "," + r.top + "," + r.right + "," + r.bottom + dInfo
                        )
                    }
                }
            }
            if (v is ViewGroup) {
                for (i in v.childCount - 1 downTo 0) {
                    val ch = v.getChildAt(i)
                    if (ch != null) stack.addLast(ch)
                }
            }
        }

        // 检查 rootView 与 start 祖先链上的 ViewOverlay 内容（只读反射，不存在则不创建）
        val overlayChecked = java.util.Collections.newSetFromMap(java.util.WeakHashMap<View, Boolean>())
        fun checkOv(view: View?) {
            if (view == null) return
            if (!overlayChecked.add(view)) return
            runCatching {
                val f = View::class.java.getDeclaredField("mOverlay")
                f.isAccessible = true
                val ovObj = f.get(view) ?: return
                for (fld in ovObj.javaClass.declaredFields) {
                    runCatching {
                        fld.isAccessible = true
                        val valObj = fld.get(ovObj) ?: return@runCatching
                        if (valObj is Drawable) {
                            XplerLog.d("[MAT] OVL_DRAW vH=" + h(view) + " cls=" + view.javaClass.simpleName + " dCls=" + valObj.javaClass.name + " dA=" + valObj.alpha + " shown=" + view.isShown)
                        } else if (valObj is java.util.List<*>) {
                            val sz = valObj.size
                            if (sz > 0) {
                                val items = valObj.take(5).joinToString(",") { e -> e?.javaClass?.simpleName + ":" + (e as? Drawable)?.alpha }
                                XplerLog.d("[MAT] OVL_LIST vH=" + h(view) + " cls=" + view.javaClass.simpleName + " sz=" + sz + " items=" + items + " shown=" + view.isShown)
                            }
                        }
                    }
                }
            }
        }
        if (start != null) {
            var cur: View? = start
            var lv = 0
            while (cur != null && lv < 12) {
                checkOv(cur)
                cur = cur.parent as? View
                lv++
            }
        }
        checkOv(rootView)
    }
}
