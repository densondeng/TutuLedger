package com.friday.wimm

import android.database.SQLException
import android.os.Looper
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.friday.wimm.ui.navigation.LoadingView
import com.friday.wimm.ui.navigation.PageData
import com.friday.wimm.ui.navigation.RefreshStatus
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PageDataTest {
    @get:Rule val compose = createComposeRule()

    private fun awaitText(text: String) {
        compose.waitUntil(8000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun cachedPageRefreshesOnlyWhenVisibleAndRetainsContentOnFailure() {
        val page = PageData<String, String>()
        val active = mutableStateOf(true)
        val version = mutableStateOf(1L)
        val reads = AtomicInteger()
        val gate = CountDownLatch(1)
        try {
            compose.setContent {
                val result = page.load("same", version.value, active.value) {
                    check(Looper.myLooper() != Looper.getMainLooper())
                    val count = reads.incrementAndGet()
                    if (count == 2) {
                        gate.await(10, TimeUnit.SECONDS)
                        throw SQLException("test")
                    }
                    "read-$count"
                }
                if (result.data == null) LoadingView("加载中")
                else {
                    Text(result.data)
                    if (active.value) RefreshStatus(result, page::retry)
                }
            }
            awaitText("read-1")
            compose.runOnIdle { active.value = false }
            compose.runOnIdle { version.value++ }
            compose.waitForIdle()
            assertEquals(1, reads.get())
            compose.runOnIdle { active.value = true }
            compose.waitUntil(8000) { reads.get() == 2 }
            compose.onNodeWithText("read-1").assertExists()
            compose.onNodeWithContentDescription("正在刷新").assertExists()
            gate.countDown()
            awaitText("更新失败，点此重试")
            compose.onNodeWithText("read-1").assertExists()
            compose.onNodeWithText("更新失败，点此重试").performClick()
            awaitText("read-3")
            compose.runOnIdle { active.value = false }
            compose.runOnIdle { active.value = true }
            compose.waitForIdle()
            assertEquals(3, reads.get())
        } finally {
            gate.countDown()
        }
    }

    @Test fun changedQueryNeverPublishesAnOlderResult() {
        val page = PageData<String, String>()
        val selected = mutableStateOf("一月")
        val started = CountDownLatch(1)
        val gate = CountDownLatch(1)
        val finished = CountDownLatch(1)
        try {
            compose.setContent {
                val month = selected.value
                val result = page.load(month, 1L) {
                    if (month == "二月") {
                        started.countDown()
                        gate.await(10, TimeUnit.SECONDS)
                        finished.countDown()
                    }
                    month
                }
                if (result.data == null) LoadingView("加载中") else Text(result.data)
            }
            awaitText("一月")
            compose.runOnIdle { selected.value = "二月" }
            awaitText("加载中")
            compose.onNodeWithText("一月").assertDoesNotExist()
            assertTrue(started.await(5, TimeUnit.SECONDS))
            compose.runOnIdle { selected.value = "三月" }
            awaitText("三月")
            gate.countDown()
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            compose.waitForIdle()
            compose.onNodeWithText("三月").assertExists()
            compose.onNodeWithText("二月").assertDoesNotExist()
        } finally {
            gate.countDown()
        }
    }
}
