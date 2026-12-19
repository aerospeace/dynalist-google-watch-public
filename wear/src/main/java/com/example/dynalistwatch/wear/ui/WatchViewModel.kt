package com.example.dynalistwatch.wear.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.dynalistwatch.wear.data.BrowseResult
import com.example.dynalistwatch.wear.data.InboxRepository
import com.example.dynalistwatch.wear.storage.TokenStore
import com.example.dynalistwatch.wear.storage.WatchAuthorization
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

class WatchViewModel(
    private val authorizationFlow: Flow<WatchAuthorization>,
    private val repository: InboxRepository
) : ViewModel() {
    constructor(tokenStore: TokenStore, repository: InboxRepository) :
        this(tokenStore.authorizationFlow, repository)
    private val _uiState = MutableStateFlow(WatchUiState())
    val uiState: StateFlow<WatchUiState> = _uiState.asStateFlow()
    private val navigationStack = mutableListOf<String>()
    private var refreshJob: Job? = null
    private var mutationJob: Job? = null
    private var authorization = WatchAuthorization("", "", 0L)

    init {
        viewModelScope.launch {
            authorizationFlow.distinctUntilChanged().collect { updated ->
                refreshJob?.cancel()
                mutationJob?.cancel()
                authorization = updated
                navigationStack.clear()
                _uiState.value = WatchUiState()
                refresh(forceRefresh = false)
            }
        }
    }

    fun refresh(forceRefresh: Boolean) {
        if (!forceRefresh && refreshJob?.isActive == true) return
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                loading = !_uiState.value.hasLoaded,
                refreshing = true,
                message = null
            )
            try {
                // Render disk/memory data first; only explicit or stale refreshes use the network.
                val cached = repository.browse(authorization, navigationStack.lastOrNull(), false)
                cached.onSuccess(::showResult)
                if (cached.isSuccess && (forceRefresh || repository.isStale())) {
                    repository.browse(authorization, navigationStack.lastOrNull(), true)
                        .onSuccess(::showResult)
                        .onFailure { showError(it, "Refresh failed. Showing saved items.") }
                } else if (cached.isFailure) {
                    showError(cached.exceptionOrNull()!!, "Could not load Inbox. Tap Refresh to retry.")
                }
            } finally {
                if (currentCoroutineContext().isActive) {
                    _uiState.value = _uiState.value.copy(loading = false, refreshing = false)
                }
            }
        }
    }

    private fun showResult(result: BrowseResult) {
        if (navigationStack.isNotEmpty() && navigationStack.last() != result.currentNodeId) {
            navigationStack.clear()
        }
        _uiState.value = _uiState.value.copy(
            loading = false,
            hasLoaded = true,
            title = result.title,
            currentNodeId = result.currentNodeId,
            canGoBack = navigationStack.isNotEmpty(),
            items = result.items
        )
    }

    private fun showError(error: Throwable, fallback: String) {
        _uiState.value = _uiState.value.copy(message = error.message ?: fallback)
    }

    fun openItem(itemId: String) {
        refreshJob?.cancel()
        navigationStack.add(itemId)
        navigate()
    }

    fun goBack() {
        if (navigationStack.isEmpty()) return
        refreshJob?.cancel()
        navigationStack.removeAt(navigationStack.lastIndex)
        navigate()
    }

    private fun navigate() {
        _uiState.value = _uiState.value.copy(canGoBack = navigationStack.isNotEmpty())
        refresh(forceRefresh = false)
    }

    fun addItem(content: String) {
        if (content.isBlank()) return
        val parentId = _uiState.value.currentNodeId
        mutate {
            repository.syncAddItem(authorization, parentId, content.trim()).getOrThrow()
            refresh(forceRefresh = true)
        }
    }

    fun deleteItem(itemId: String) {
        mutate {
            // Keep the item if the server rejects the deletion or the watch is offline.
            repository.syncDeleteItem(authorization, itemId).getOrThrow()
            refresh(forceRefresh = false)
        }
    }

    private fun mutate(operation: suspend () -> Unit) {
        if (mutationJob?.isActive == true || !_uiState.value.hasLoaded) return
        mutationJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(saving = true, message = null)
            try {
                operation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showError(error, "Could not save the change. Try again.")
            } finally {
                _uiState.value = _uiState.value.copy(saving = false)
            }
        }
    }

    class Factory(
        private val tokenStore: TokenStore,
        private val repository: InboxRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            WatchViewModel(tokenStore, repository) as T
    }
}
