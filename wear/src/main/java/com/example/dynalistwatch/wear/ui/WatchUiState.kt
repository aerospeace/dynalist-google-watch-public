package com.example.dynalistwatch.wear.ui

import com.example.dynalistwatch.wear.data.WatchListItem

data class WatchUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val saving: Boolean = false,
    val hasLoaded: Boolean = false,
    val title: String = "Inbox",
    val currentNodeId: String? = null,
    val canGoBack: Boolean = false,
    val items: List<WatchListItem> = emptyList(),
    val message: String? = null
)
