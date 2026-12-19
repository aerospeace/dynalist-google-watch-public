package com.example.dynalistwatch.wear.ui

import androidx.lifecycle.ViewModelStore
import com.example.dynalistwatch.wear.data.FakeDynalistApi
import com.example.dynalistwatch.wear.data.InboxRepository
import com.example.dynalistwatch.wear.storage.WatchAuthorization
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WatchViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private val api = FakeDynalistApi()
    private val authorizations = MutableStateFlow(
        WatchAuthorization("https://dynalist.example.com", "token", Long.MAX_VALUE)
    )
    private lateinit var viewModel: WatchViewModel

    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        viewModel = WatchViewModel(authorizations, InboxRepository(api, dispatcher))
        store.put("watch", viewModel)
    }
    @After fun cleanup() { store.clear(); Dispatchers.resetMain() }

    @Test fun refreshKeepsExistingItemsVisibleAndScrollable() = runTest(dispatcher) {
        runCurrent()
        val items = viewModel.uiState.value.items
        val gate = CompletableDeferred<Unit>()
        api.onRead = { gate.await(); FakeDynalistApi.document() }
        viewModel.refresh(true)
        runCurrent()
        assertTrue(viewModel.uiState.value.refreshing)
        assertFalse(viewModel.uiState.value.loading)
        assertEquals(items, viewModel.uiState.value.items)
        gate.complete(Unit)
        runCurrent()
        assertFalse(viewModel.uiState.value.refreshing)
    }

    @Test fun navigationCancelsPendingRefreshAndUsesCache() = runTest(dispatcher) {
        runCurrent()
        val gate = CompletableDeferred<Unit>()
        api.onRead = { gate.await(); FakeDynalistApi.document() }
        viewModel.refresh(true)
        runCurrent()
        viewModel.openItem("folder")
        runCurrent()
        assertEquals("Folder", viewModel.uiState.value.title)
        assertEquals("Nested task", viewModel.uiState.value.items.single().text)
        assertFalse(viewModel.uiState.value.loading)
    }

    @Test fun rejectedDeleteKeepsItemAndReportsError() = runTest(dispatcher) {
        runCurrent()
        api.failDelete = true
        viewModel.deleteItem("leaf")
        runCurrent()
        assertTrue(viewModel.uiState.value.items.any { it.id == "leaf" })
        assertNotNull(viewModel.uiState.value.message)
        assertFalse(viewModel.uiState.value.saving)
    }

    @Test fun repeatedSaveDoesNotCreateDuplicateRequests() = runTest(dispatcher) {
        runCurrent()
        val gate = CompletableDeferred<Unit>()
        api.onInsert = { gate.await() }
        viewModel.addItem("New task")
        viewModel.addItem("New task")
        runCurrent()
        assertEquals(1, api.inserts)
        assertTrue(viewModel.uiState.value.saving)
        gate.complete(Unit)
        runCurrent()
    }

    @Test fun newTokenClearsPreviousNavigationAndContentOnFailure() = runTest(dispatcher) {
        runCurrent()
        viewModel.openItem("folder")
        runCurrent()
        api.onRead = { error("offline") }
        authorizations.value = authorizations.value.copy(accessToken = "another-account")
        runCurrent()
        assertTrue(viewModel.uiState.value.items.isEmpty())
        assertFalse(viewModel.uiState.value.canGoBack)
        assertNotNull(viewModel.uiState.value.message)
    }
}
