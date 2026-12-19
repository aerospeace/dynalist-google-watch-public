package com.example.dynalistwatch.wear

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.dynalistwatch.wear.data.WatchListItem
import com.example.dynalistwatch.wear.ui.WatchUiState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class WatchScreenTest {
    @get:Rule val rule = createComposeRule()
    private val state = mutableStateOf(WatchUiState(loading = false, hasLoaded = true,
        items = List(1_000) { WatchListItem("$it", "Task $it", false, 0, 0) }))
    private var deleted: String? = null

    private fun showScreen() {
        rule.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                WatchScreen(state.value, {}, { deleted = it }, {}, {}, {})
            }
        }
    }

    @Test fun thousandItemsAreLazyAndLastItemCanBeReached() {
        showScreen()
        rule.onAllNodes(hasText("Task", substring = true)).fetchSemanticsNodes().let { assertTrue(it.size < 30) }
        rule.onNode(hasScrollAction()).performScrollToIndex(999)
        rule.onNodeWithText("Task 999").assertIsDisplayed()
    }

    @Test fun refreshKeepsScrollPositionAndVisibleRows() {
        showScreen()
        rule.onNode(hasScrollAction()).performScrollToIndex(500)
        rule.onNodeWithText("Task 500").assertIsDisplayed()
        rule.runOnIdle { state.value = state.value.copy(refreshing = true) }
        rule.onNodeWithText("Task 500").assertIsDisplayed()
        rule.runOnIdle { state.value = state.value.copy(refreshing = false, message = "Offline") }
        rule.onNodeWithText("Task 500").assertIsDisplayed()
    }

    @Test fun returningToFolderRestoresScrollPosition() {
        showScreen()
        rule.onNode(hasScrollAction()).performScrollToIndex(500)
        val inbox = state.value
        rule.runOnIdle {
            state.value = inbox.copy(currentNodeId = "folder", title = "Folder", items = inbox.items.take(1))
        }
        rule.onNodeWithText("Folder").assertIsDisplayed()
        rule.runOnIdle { state.value = inbox }
        rule.onNodeWithText("Task 500").assertIsDisplayed()
    }

    @Test fun rotaryInputScrollsTheList() {
        showScreen()
        rule.waitForIdle()
        val before = rule.onAllNodes(hasText("Task", substring = true))
            .fetchSemanticsNodes().map { it.id }
        val coordinates = MotionEvent.PointerCoords().apply {
            setAxisValue(MotionEvent.AXIS_SCROLL, -10f)
        }
        val pointer = MotionEvent.PointerProperties().apply { id = 0 }
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1,
            arrayOf(pointer), arrayOf(coordinates), 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_ROTARY_ENCODER, 0)
        try {
            assertTrue(InstrumentationRegistry.getInstrumentation().uiAutomation.injectInputEvent(event, true))
        } finally { event.recycle() }
        rule.waitUntil(5_000) {
            rule.onAllNodes(hasText("Task", substring = true)).fetchSemanticsNodes().map { it.id } != before
        }
    }

    @Test fun longPressRequiresExplicitDeleteConfirmation() {
        showScreen()
        rule.onNodeWithText("Task 0").performTouchInput { longClick() }
        assertNull(deleted)
        rule.onNodeWithText("Delete item").performScrollTo().performClick()
        rule.runOnIdle { assertEquals("0", deleted) }
    }
}
