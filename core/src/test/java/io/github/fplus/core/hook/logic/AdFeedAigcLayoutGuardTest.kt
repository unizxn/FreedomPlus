// Kotlin · AdFeedAigcLayoutGuardTest.kt · JUnit 4 / JVM 11 · AIGC 布局判定边界
package io.github.fplus.core.hook.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdFeedAigcLayoutGuardTest {
    @Test
    fun healthy_layout_is_not_skipped() {
        assertFalse(AdFeedAigcLayoutGuard.shouldSkip(AdFeedAigcLayoutGuard.LayoutProbe(true, emptyList())))
    }

    @Test
    fun missing_container_is_skipped() {
        assertTrue(AdFeedAigcLayoutGuard.shouldSkip(AdFeedAigcLayoutGuard.LayoutProbe(false, emptyList())))
        assertTrue(AdFeedAigcLayoutGuard.shouldSkip(AdFeedAigcLayoutGuard.LayoutProbe(false, listOf("omm"))))
    }

    @Test
    fun each_required_view_missing_is_skipped() {
        for (name in AdFeedAigcLayoutGuard.REQUIRED_VIEW_NAMES) {
            assertTrue(
                "missing $name should skip",
                AdFeedAigcLayoutGuard.shouldSkip(AdFeedAigcLayoutGuard.LayoutProbe(true, listOf(name))),
            )
        }
    }

    @Test
    fun multiple_missing_views_are_skipped() {
        assertTrue(
            AdFeedAigcLayoutGuard.shouldSkip(
                AdFeedAigcLayoutGuard.LayoutProbe(true, listOf("omm", "4tm", "6v=")),
            ),
        )
    }

    @Test
    fun unresolved_layout_fails_open() {
        assertFalse(AdFeedAigcLayoutGuard.shouldSkip(null))
    }

    @Test
    fun required_views_include_all_41_5_0_aigc_children() {
        assertEquals(
            setOf("omm", "4tm", "6v=", "ogv", "4jk", "gz3"),
            AdFeedAigcLayoutGuard.REQUIRED_VIEW_NAMES.toSet(),
        )
    }

    @Test
    fun fallback_ids_cover_container_and_all_required_views() {
        assertEquals(
            setOf(AdFeedAigcLayoutGuard.CONTAINER_NAME) + AdFeedAigcLayoutGuard.REQUIRED_VIEW_NAMES,
            AdFeedAigcLayoutGuard.FALLBACK_IDS.keys,
        )
    }
}