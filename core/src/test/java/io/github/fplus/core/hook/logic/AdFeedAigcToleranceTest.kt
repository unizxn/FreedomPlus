// Kotlin · AdFeedAigcToleranceTest.kt · JUnit 4 / JVM 11 · AIGC NPE 匹配边界
package io.github.fplus.core.hook.logic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdFeedAigcToleranceTest {
    private val component = AdFeedAigcTolerance.CLASS_NAME

    private fun frame(className: String, methodName: String): StackTraceElement =
        StackTraceElement(className, methodName, "SourceFile", 1)

    private fun npe(message: String?, vararg frames: StackTraceElement): NullPointerException {
        val throwable = if (message == null) NullPointerException() else NullPointerException(message)
        throwable.stackTrace = frames.toTypedArray()
        return throwable
    }

    @Test
    fun matches_observed_onbind_npe() {
        val throwable = npe(
            null,
            frame(component, "LJJII"),
            frame("com.ss.android.ugc.aweme.ad.base.component.BaseAdFeedLifecycleDispatcher", "LJJIZ"),
            frame("com.ss.android.ugc.aweme.feed.adapter.VideoViewHolder", "bind"),
        )
        assertTrue(AdFeedAigcTolerance.isExpectedNpe(throwable))
    }

    @Test
    fun matches_when_intrinsics_frame_is_on_top() {
        val throwable = npe(
            null,
            frame("kotlin.jvm.internal.Intrinsics", "throwNpe"),
            frame(component, "LJJII"),
            frame("com.ss.android.ugc.aweme.feed.adapter.VideoViewHolder", "bind"),
        )
        assertTrue(AdFeedAigcTolerance.isExpectedNpe(throwable))
    }

    @Test
    fun matches_nested_component_class() {
        val throwable = npe(null, frame(component + "\$Inner", "LJJII"))
        assertTrue(AdFeedAigcTolerance.isExpectedNpe(throwable))
    }

    @Test
    fun rejects_npe_with_message() {
        assertFalse(AdFeedAigcTolerance.isExpectedNpe(npe("Attempt to invoke ...", frame(component, "LJJII"))))
    }

    @Test
    fun rejects_other_exception_types() {
        val throwable = IllegalStateException()
        throwable.stackTrace = arrayOf(frame(component, "LJJII"))
        assertFalse(AdFeedAigcTolerance.isExpectedNpe(throwable))
    }

    @Test
    fun rejects_same_prefix_class() {
        assertFalse(AdFeedAigcTolerance.isExpectedNpe(npe(null, frame(component + "Extra", "LJJII"))))
    }

    @Test
    fun rejects_unbind_and_other_methods() {
        assertFalse(AdFeedAigcTolerance.isExpectedNpe(npe(null, frame(component, "LJJIJLIJ"))))
        assertFalse(AdFeedAigcTolerance.isExpectedNpe(npe(null, frame(component, "LJJIJL"))))
    }

    @Test
    fun rejects_matching_frame_beyond_limit() {
        val frames = Array(AdFeedAigcTolerance.STACK_FRAME_LIMIT) {
            frame("kotlin.jvm.internal.Intrinsics", "checkNotNull")
        } + frame(component, "LJJII")
        assertFalse(AdFeedAigcTolerance.isExpectedNpe(npe(null, *frames)))
    }

    @Test
    fun rejects_null_throwable_and_empty_stack() {
        assertFalse(AdFeedAigcTolerance.isExpectedNpe(null))
        assertFalse(AdFeedAigcTolerance.isExpectedNpe(npe(null)))
    }
}
