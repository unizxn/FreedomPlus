package io.github.fplus.core.hook.logic

import android.app.Application
import android.view.View
import android.view.ViewGroup
import java.lang.reflect.Method

/** 只读诊断辅助：反射/视图/线程栈摘要；所有调用失败都返回可读字符串，不抛异常。 */
object AigcProbeTools {
    fun hostApplication(): Application? = runCatching {
        val activityThread = Class.forName("android.app.ActivityThread")
        activityThread.getMethod("currentApplication").invoke(null) as? Application
    }.getOrNull()

    fun processName(): String = runCatching {
        val activityThread = Class.forName("android.app.ActivityThread")
        activityThread.getMethod("currentProcessName").invoke(null) as? String ?: "?"
    }.getOrDefault("?")

    fun callStack(limit: Int = 8): String = runCatching {
        Thread.currentThread().stackTrace.asSequence()
            .filter { f ->
                val c = f.className
                !c.startsWith("java.lang.reflect.") &&
                    !c.startsWith("io.github.xpler.") &&
                    !c.startsWith("org.matrix.") &&
                    !c.startsWith("com.bytedance.qmi.") &&
                    !c.startsWith("android.os.") &&
                    !c.startsWith("android.app.ActivityThread") &&
                    !c.startsWith("kotlin.jvm.internal.") &&
                    !c.contains("LSPHooker") &&
                    !c.contains("HookBridge") &&
                    !c.contains("AigcBindProbe") &&
                    !c.contains("HAdFeedAigcLayoutGuard") &&
                    !c.contains("AigcProbeTools")
            }
            .take(limit)
            .joinToString(" <- ") { it.className.substringAfterLast('.') + "." + it.methodName }
    }.getOrDefault("?")

    fun describeView(label: String, view: View?): String {
        if (view == null) return label + "=null"
        val cls = view.javaClass.name
        val hash = System.identityHashCode(view)
        val vis = runCatching { view.visibility }.getOrNull()
        val attached = runCatching { view.isAttachedToWindow }.getOrNull()
        val parentHash = runCatching { view.parent?.let { System.identityHashCode(it) } }.getOrNull()
        val lp = runCatching { view.layoutParams }.getOrNull()
        val lpDesc = if (lp == null) "lp=null" else "lp=" + lp.javaClass.simpleName + "(" + lp.width + "x" + lp.height + ")"
        return label + "=" + cls + "@" + hash + " vis=" + vis + " attached=" + attached +
            " parent=" + parentHash + " " + lpDesc
    }

    /** 宿主实际使用的视图查找包装：41.5.0 为 com.GlobalProxyLancet.E(int, View)，旧版为 X.0Xxo.LLZLLLL(int, View)。 */
    fun resolveLlzMethod(loader: ClassLoader?): Method? = runCatching {
        val cl = Class.forName("X.0Xxo", false, loader)
        cl.getMethod("LLZLLLL", Int::class.javaPrimitiveType!!, View::class.java).apply { isAccessible = true }
    }.getOrNull() ?: runCatching {
        val cl = Class.forName("com.GlobalProxyLancet", false, loader)
        cl.getMethod("E", Int::class.javaPrimitiveType!!, View::class.java).apply { isAccessible = true }
    }.getOrNull()

    fun llzLookup(method: Method?, root: View?, id: Int): String {
        if (root == null) return "root=null"
        if (method == null) return "llz=unresolved"
        return runCatching {
            val view = method.invoke(null, id, root) as? View
            if (view == null) "null" else view.javaClass.simpleName + "@" + System.identityHashCode(view)
        }.getOrElse { e ->
            "ERR:" + e.javaClass.simpleName + ":" + (e.cause?.javaClass?.simpleName ?: "") + ":" + (e.cause?.message ?: e.message)
        }
    }

    fun findFieldValue(obj: Any?, name: String): Any? {
        if (obj == null) return null
        var clazz: Class<*>? = obj.javaClass
        while (clazz != null && clazz != Any::class.java) {
            val f = runCatching { clazz!!.getDeclaredField(name) }.getOrNull()
            if (f != null) return runCatching { f.isAccessible = true; f.get(obj) }.getOrNull()
            clazz = clazz.superclass
        }
        return null
    }

    fun findOuterObject(obj: Any?, classNamePart: String): Any? {
        if (obj == null) return null
        return runCatching {
            obj.javaClass.declaredFields.asSequence()
                .filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) }
                .mapNotNull { f -> runCatching { f.isAccessible = true; f.get(obj) }.getOrNull() }
                .firstOrNull { it.javaClass.name.contains(classNamePart) }
        }.getOrNull()
    }

    fun fieldSummary(label: String, obj: Any?, maxFields: Int = 40): String {
        if (obj == null) return label + "=null"
        val sb = StringBuilder()
        sb.append(label).append("=").append(obj.javaClass.name).append("@").append(System.identityHashCode(obj))
        var clazz: Class<*>? = obj.javaClass
        var count = 0
        val seen = HashSet<String>()
        while (clazz != null && clazz != Any::class.java && count < maxFields) {
            for (f in clazz.declaredFields) {
                if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                if (!seen.add(f.name)) continue
                if (count >= maxFields) break
                val v = runCatching { f.isAccessible = true; f.get(obj) }.getOrNull()
                sb.append(' ').append(f.name).append('=').append(valueSummary(v))
                count++
            }
            clazz = clazz.superclass
        }
        return sb.toString()
    }

    fun valueSummary(v: Any?): String = when (v) {
        null -> "null"
        is String -> if (v.length > 80) "\"" + v.take(80) + "...\"" else "\"" + v + "\""
        is Number, is Boolean, is Char -> v.toString()
        is View -> v.javaClass.simpleName + "@" + System.identityHashCode(v)
        else -> v.javaClass.simpleName + "@" + System.identityHashCode(v)
    }

    fun mapSummary(map: Any?, maxEntries: Int = 30): String {
        if (map !is Map<*, *>) return "notMap:" + (map?.javaClass?.name ?: "null")
        val entries = map.entries.take(maxEntries).joinToString(", ") { e ->
            val key = e.key?.toString() ?: "null"
            val value = e.value
            val vd = if (value == null) "null" else value.javaClass.simpleName + "@" + System.identityHashCode(value)
            key + "->" + vd
        }
        return "size=" + map.size + "{" + entries + "}"
    }

    fun childSummary(container: View?, maxChildren: Int = 20): String {
        if (container == null) return "children=null"
        if (container !is ViewGroup) return "notViewGroup:" + container.javaClass.name
        val count = container.childCount
        val items = (0 until minOf(count, maxChildren)).joinToString(", ") { i ->
            val c = container.getChildAt(i)
            c.javaClass.simpleName + "@" + System.identityHashCode(c) + "#id=0x" + c.id.toString(16)
        }
        return "children=" + count + "[" + items + (if (count > maxChildren) ", ..." else "") + "]"
    }

    fun noArgResult(obj: Any?, methodName: String): String {
        if (obj == null) return "obj=null"
        return runCatching {
            val r = obj.javaClass.getMethod(methodName).invoke(obj)
            r?.toString() ?: "null"
        }.getOrElse { e ->
            "ERR:" + e.javaClass.simpleName + ":" + (e.cause?.javaClass?.simpleName ?: "") + ":" + (e.cause?.message ?: e.message)
        }
    }
}