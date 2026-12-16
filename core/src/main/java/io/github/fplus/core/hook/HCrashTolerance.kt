package io.github.fplus.core.hook

import android.view.View
import com.freegang.ktutils.app.KAppUtils
import com.freegang.ktutils.log.KLogCat
import com.ss.android.ugc.aweme.common.widget.VerticalViewPager
import com.ss.android.ugc.aweme.kiwi.model.QModel
import io.github.fplus.core.base.BaseHook
import io.github.fplus.core.config.ConfigV1
import io.github.fplus.core.helper.DexkitBuilder
import io.github.fplus.core.hook.logic.AdFeedAigcTolerance
import io.github.xpler.core.XplerLog
import io.github.xpler.core.entity.CallMethods
import io.github.xpler.core.entity.NoneHook
import io.github.xpler.core.hookBlockRunning
import io.github.xpler.core.proxy.MethodParam

/// 崩溃容错，处理官方可能造成的系列崩溃问题
class HCrashTolerance {
    companion object {
        const val TAG = "HCrashTolerance"

        /** 暂停链路的动画组件（抖音 31.7.1 实测类名，未被混淆） */
        internal const val FEED_WIDGET_ANIM =
            "com.ss.android.ugc.aweme.feed.plato.business.contentconsumption.widget.FeedWidgetAnimComponent"

        /** 暂停链路的根组件，作为类名漂移时的第二道网 */
        internal const val FEED_COMPONENTS_ROOT =
            "com.ss.android.ugc.aweme.feed.plato.core.FeedComponentsRoot"

        /** 广告 AIGC 提示条组件（抖音 40.3.0 未混淆类名） */
        internal const val AD_FEED_AIGC =
            "com.ss.android.ugc.aweme.ad.feed.aigc.AdFeedAigcComponent"

        private var pauseNpeSwallowed = 0
        private var pauseNpeLastLogAt = 0L

        /** 读取宿主（抖音）版本名，仅用于诊断日志；失败返回 ?。 */
        internal fun hostVersionName(): String = runCatching {
            val activityThread = Class.forName("android.app.ActivityThread")
            val app = activityThread.getMethod("currentApplication").invoke(null) as? android.app.Application
            app?.let { KAppUtils.getVersionName(it) } ?: "?"
        }.getOrDefault("?")

        /**
         * 定向吞掉「暂停链路里 FeedItemFragmentVM 为空」的 NPE。
         *
         * 特征（抖音 31.7.1 实测）：
         * ```
         * NullPointerException: Attempt to invoke virtual method
         *   'QLiveData FeedItemFragmentVM.getFeedAnimation()' on a null object reference
         * at VideoViewHolder.LJIILIIL
         * at FeedWidgetAnimComponent.handlePauseP
         * ```
         * 触发路径是「点侧边栏切 tab」→ StateManager.onNodeShow 写状态 LiveData →
         * 观察者调 handlePauseP → 当前页 ViewHolder 的 VM 尚未初始化。
         *
         * 只认 `NullPointerException` + message 关键字，别的异常一律照抛，避免掩盖真实问题。
         */
        internal fun swallowPauseNpe(params: MethodParam, from: String): Boolean {
            val throwable = params.throwable ?: return false
            if (throwable !is NullPointerException) return false

            val message = throwable.message ?: return false
            if (!message.contains("getFeedAnimation") && !message.contains("FeedItemFragmentVM")) {
                return false
            }

            params.setThrowable(null)
            pauseNpeSwallowed++

            // 限速：切 tab 时可能连续触发多次，避免刷日志
            val now = System.currentTimeMillis()
            if (now - pauseNpeLastLogAt < 1000L) return true
            pauseNpeLastLogAt = now
            KLogCat.tagI(TAG, "已拦截暂停链路 NPE 第${pauseNpeSwallowed}次(来自$from): $message")
            return true
        }
    }

    val config get() = ConfigV1.get()

    init {
        HPoiFeed()
        HLivePhoto()
        HTabLanding()
        HFeedPagerPopulate()
        HFeedPauseNpe()
        HFeedPauseNpeRoot()
        HAdFeedAigcNpe()
        HAdFeedAigcBindNet()
        KLogCat.tagI(TAG, "crash tolerance hooks installed")
    }

    inner class HPoiFeed : BaseHook(), CallMethods {
        override fun setTargetClass(): Class<*> {
            return findClass("com.ss.android.ugc.aweme.poi.anchor.poi.flavor.PoiFeedAnchor")
        }

        override fun callOnBeforeMethods(params: MethodParam) {

        }

        override fun callOnAfterMethods(params: MethodParam) {
            hookBlockRunning(params) {
                resultOrThrowable
            }.onFailure {
                params.setThrowable(null)
                // KToastUtils.show(KAppUtils.getApplication, "尝试崩溃拦截:${it.message}")
            }
        }
    }

    inner class HLivePhoto : BaseHook() {

        override fun setTargetClass(): Class<*> {
            return DexkitBuilder.livePhotoClazz ?: NoneHook::class.java
        }

        @OnAfter
        fun methodAfter(params: MethodParam, qModel: QModel?) {
            hookBlockRunning(params) {
                resultOrThrowable
            }.onFailure {
                params.setThrowable(null)
                // KToastUtils.show(KAppUtils.getApplication, "尝试崩溃拦截:${it.message}")
            }
        }
    }

    inner class HTabLanding : BaseHook() {

        override fun setTargetClass(): Class<*> {
            return DexkitBuilder.tabLandingClazz ?: NoneHook::class.java
        }

        // 40.6.0 适配：原写法 `@OnAfter` + `(params, item: VideoItemParams?)` 会被 xpler 解析成
        // paramTypes=[VideoItemParams]，而目标类（TabLandGuideModule）在 40.6.0 的 22 个方法
        // 无一接收该类型，必然绑不上。改为按方法名绑定且不声明额外参数（只按名字过滤）。
        @OnAfter("onCreateView")
        fun methodAfter(params: MethodParam) {
            hookBlockRunning(params) {
                resultOrThrowable
            }.onFailure {
                params.setThrowable(null)
                // KToastUtils.show(KAppUtils.getApplication, "尝试崩溃拦截:${it.message}")
            }
        }
    }

    /**
     * 【崩溃容错】`VerticalViewPager.populate` 的 PagerAdapter 数量失配断言。
     *
     * ## 崩的是什么
     * ```
     * java.lang.IllegalStateException: The application's PagerAdapter changed the adapter's
     * contents without calling PagerAdapter#notifyDataSetChanged! Expected adapter item count: 13,
     * found: 15 Pager id: com.ss.android.ugc.aweme:id/viewpager
     * Pager class: class com.ss.android.ugc.aweme.common.widget.RTViewPager
     * Problematic adapter: class X.C1790160wg5
     *   at VerticalViewPager.LJJIJIL(populate)
     *   at VerticalViewPager.LJJIJIIJIL         ← 只有一句 LJJIJIL(this.h)
     *   at X.1YgM.run                           ← 真身 X.RunnableC2797451YgM，VerticalViewPager 的私有
     *   at X.1YgP.run                              Runnable（AOSP mEndScrollRunnable 那一套：
     *   at bytex.async.stack.broken_chain...       setScrollState(IDLE) 后 populate），被 ByteX
     *                                              broken_chain 拆成了两个 run 块
     * ```
     *
     * ## 这不是抖音的「检测」
     * `LJJIJIL(int)` = `populate(int newCurrentItem)`，头部就是 AOSP ViewPager 的原生自洽检查：
     * ```
     * int count = this.g.getCount();
     * if (count == this.b) { ...正常装载... }   // b = mExpectedAdapterCount
     * else throw new IllegalStateException("... Expected adapter item count: " + this.b
     *                                      + ", found: " + count + ...);
     * ```
     * `this.b` **只在** `notifyDataSetChanged()` → `dataSetChanged()` 里被写成当时的 `getCount()`。
     * 契约是「两次 notify 之间 getCount() 恒定」；任何在两次 notify 之间改变 `getCount()` 的东西
     * ——模块 hook 或宿主自身的插入/删除竞态——都会在滚动结束那一刻炸掉。
     * 与签名校验、反调试、账号风控都无关。
     *
     * ## 兜底策略
     * 1. 只吞这一条（`IllegalStateException` 且 message 含 `PagerAdapter`），别的异常照旧抛出，
     *    避免把真实问题藏起来；
     * 2. 下一帧（post 到主线程，避免在 populate 里再进 populate）调一次
     *    `adapter.notifyDataSetChanged()`，让抖音自己把 `b` 刷成当前 `getCount()`，
     *    pager 随后能正常装载 —— 不依赖任何混淆字段名，版本无关。
     *
     * 注意：这只是「不崩」的安全网。真凶（旧版 `HFeedAdFilter` 改写 `getCount()`）必须从根上
     * 修掉，否则表现为「不崩但翻不动页」。
     */
    inner class HFeedPagerPopulate : BaseHook() {
        private var swallowed = 0
        private var lastRecoverAt = 0L

        override fun setTargetClass(): Class<*> {
            return VerticalViewPager::class.java
        }

        /** `LJJIJIL(int)` 是 final public 的 populate；onAfter 里能拿到被抛出的异常 */
        @OnAfter("LJJIJIL")
        fun populateAfter(params: MethodParam) {
            val th = params.throwable ?: return
            if (th !is IllegalStateException) return
            if (th.message?.contains("PagerAdapter") != true) return

            params.setThrowable(null)
            swallowed++
            KLogCat.tagI(
                TAG,
                "已吞掉 PagerAdapter 数量失配异常(第${swallowed}次): " +
                    "${th.message?.substringBefore(" Pager id").orEmpty()}",
            )

            // 限速：notify 本身会重挂 b 并触发新一轮 populate，若 count 仍在抖动就别死循环
            val now = System.currentTimeMillis()
            if (now - lastRecoverAt < 300L) return
            lastRecoverAt = now

            val pager = params.thisObject ?: return
            refresh {
                runCatching {
                    val adapter = pager.javaClass.getMethod("getAdapter").invoke(pager)
                        ?: return@runCatching
                    adapter.javaClass.getMethod("notifyDataSetChanged").invoke(adapter)
                }.onFailure { XplerLog.e(it) }
            }
        }
    }

    /**
     * 【崩溃容错】`FeedWidgetAnimComponent.handlePauseP` 抛出
     * `FeedItemFragmentVM.getFeedAnimation()` 的 NPE。
     *
     * 成因见 [swallowPauseNpe] 的注释：该 ViewHolder 的 VM 为空，暂停时被判空指针。
     * Root cause already fixed elsewhere: nothing is intercepted on `bind`, so the VM is
     * initialized normally. 这里只是最后一道网，覆盖宿主自身或其它模块造成的同款异常 ——
     * 不吞则整个进程被 `KAppCrashUtils` 结束（表现为「抖音异常退出!」）。
     */
    inner class HFeedPauseNpe : BaseHook() {
        override fun setTargetClass(): Class<*> {
            return findClass(FEED_WIDGET_ANIM)
        }

        @OnAfter("handlePauseP")
        fun handlePauseAfter(params: MethodParam) {
            swallowPauseNpe(params, "FeedWidgetAnimComponent")
        }
    }

    /**
     * 同上，目标换成 `FeedComponentsRoot.handlePauseP`：
     * 组件类名若在后续版本漂移，[HFeedPauseNpe] 会静默失效，
     * 由这一层在异常冒泡到根组件时兜住。
     */
    inner class HFeedPauseNpeRoot : BaseHook() {
        override fun setTargetClass(): Class<*> {
            return findClass(FEED_COMPONENTS_ROOT)
        }

        @OnAfter("handlePauseP")
        fun handlePauseAfter(params: MethodParam) {
            swallowPauseNpe(params, "FeedComponentsRoot")
        }
    }

    /**
     * 【崩溃容错】`AdFeedAigcComponent` 的 AIGC 提示条子 View 缺失。
     *
     * 40.3.0 反编译：onBind（LJJII）对 `R.id.oul`、`R.id.oog`、`R.id.g0w` 等子 View 做单参
     * `Intrinsics.checkNotNull(view)`（无 message），但该组件会被绑到没有这些子 View 的转发布局，
     * 判定直接抛 NPE（message 为 null），模块的全局崩溃页随即把抖音结束。
     *
     * 只认 `NullPointerException` + `message == null` + 栈前 8 帧精确命中
     * `AdFeedAigcComponent.LJJII` 的异常，其它异常照抛；`LJJIJLIJ`（unBind）只隐藏容器、
     * 不遍历子 View，与这条 NPE 不同源，因此不挂 unBind hook。
     */
    inner class HAdFeedAigcNpe : BaseHook() {
        private var swallowed = 0
        private var lastLogAt = 0L

        override fun setTargetClass(): Class<*> {
            val clazz = findClass(AD_FEED_AIGC)
            if (clazz == NoneHook::class.java) {
                KLogCat.tagI(TAG, "WARN AdFeedAigc target not found, host=${hostVersionName()}")
            } else {
                KLogCat.tagI(TAG, "AdFeedAigc target=${clazz.name} host=${hostVersionName()}")
            }
            return clazz
        }

        @OnAfter("LJJII")
        fun onBindAfter(params: MethodParam) {
            swallow(params)
        }

        private fun swallow(params: MethodParam): Boolean {
            val throwable = params.throwable ?: return false
            if (!AdFeedAigcTolerance.isExpectedNpe(throwable)) return false

            params.setThrowable(null)
            swallowed++
            hideBanner(params.thisObject)

            // 每个进程首次记录栈帧；后续限速，避免刷日志
            val now = System.currentTimeMillis()
            if (swallowed == 1) {
                lastLogAt = now
                KLogCat.tagI(TAG, "已拦截 AdFeedAigc NPE 第1次: ${AdFeedAigcTolerance.topFrames(throwable)}")
            } else if (now - lastLogAt >= 1000L) {
                lastLogAt = now
                KLogCat.tagI(TAG, "已拦截 AdFeedAigc NPE 第${swallowed}次")
            }
            return true
        }

        /**
         * 隐藏 AIGC 提示条容器。
         *
         * 不写死 `LJJJLIIL` 这类混淆方法名：按「无参 + 返回类型可赋给 View」在组件类里找，
         * 40.3.0 唯一命中的就是那个懒加载 LinearLayout。找不到或取不到就静默放弃。
         */
        private fun hideBanner(component: Any?) {
            component ?: return
            runCatching {
                val getter = component.javaClass.declaredMethods.firstOrNull {
                    it.parameterTypes.isEmpty() && View::class.java.isAssignableFrom(it.returnType)
                } ?: return@runCatching
                getter.isAccessible = true
                val view = getter.invoke(component) as? View ?: return@runCatching
                refresh { view.visibility = View.GONE }
            }.onFailure { XplerLog.e(it) }
        }
    }

    /**
     * 【崩溃容错·最后一道】同一条 NPE 若从组件方法逃到 `VideoViewHolder.bind`，在这里吞掉。
     *
     * 组件类可能由宿主动态 classloader 加载，启动时 findClass 找不到，组件级钩子就不会注册；
     * VideoViewHolder 是主 feed 已验证可 hook 的入口，这里不依赖组件类是否存在。
     * 只认栈前 8 帧精确命中 `AdFeedAigcComponent.LJJII` 的无 message NPE，其它异常照抛。
     */
    inner class HAdFeedAigcBindNet : BaseHook() {
        private var swallowed = 0
        private var lastLogAt = 0L

        override fun setTargetClass(): Class<*> {
            val clazz = DexkitBuilder.videoViewHolderClazz ?: NoneHook::class.java
            if (clazz == NoneHook::class.java) {
                KLogCat.tagI(TAG, "WARN AdFeedAigc bind net target not found, host=${hostVersionName()}")
            } else {
                KLogCat.tagI(TAG, "AdFeedAigc bind net target=${clazz.name} host=${hostVersionName()}")
            }
            return clazz
        }

        @OnAfter("bind")
        fun bindAfter(params: MethodParam) {
            val throwable = params.throwable ?: return
            if (!AdFeedAigcTolerance.isExpectedNpe(throwable)) return

            params.setThrowable(null)
            swallowed++

            val now = System.currentTimeMillis()
            if (swallowed == 1 || now - lastLogAt >= 1000L) {
                lastLogAt = now
                KLogCat.tagI(TAG, "WARN 已拦截 AdFeedAigc bind 兜底 NPE 第${swallowed}次: ${AdFeedAigcTolerance.topFrames(throwable)}")
            }
        }
    }
}
