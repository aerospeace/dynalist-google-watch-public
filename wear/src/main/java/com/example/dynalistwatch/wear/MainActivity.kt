package com.example.dynalistwatch.wear

import android.app.Activity
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.input.RemoteInputIntentHelper
import com.example.dynalistwatch.wear.data.DynalistServiceFactory
import com.example.dynalistwatch.wear.sync.InboxRefreshScheduler
import com.example.dynalistwatch.wear.ui.WatchUiState
import com.example.dynalistwatch.wear.ui.WatchViewModel

class MainActivity : ComponentActivity() {
    private val viewModel by viewModels<WatchViewModel> {
        WatchViewModel.Factory(
            tokenStore = com.example.dynalistwatch.wear.storage.TokenStore(this),
            repository = DynalistServiceFactory.repository(applicationContext)
        )
    }

    private val textInputLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val data = result.data ?: return@registerForActivityResult
            val content = RemoteInput.getResultsFromIntent(data)
                ?.getCharSequence(KEY_NEW_ITEM_TEXT)
                ?.toString()
                ?.trim()
                .orEmpty()
            if (content.isNotBlank()) {
                viewModel.addItem(content)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        InboxRefreshScheduler.schedule(applicationContext)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                    WatchScreen(
                        uiState = uiState,
                        onClickItem = { id -> viewModel.openItem(id) },
                        onDeleteItem = { id -> viewModel.deleteItem(id) },
                        onBack = { viewModel.goBack() },
                        onAdd = { openRemoteInput() },
                        onRefresh = { viewModel.refresh(forceRefresh = true) }
                    )

                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh(forceRefresh = false)
    }

    private fun openRemoteInput() {
        val intent: Intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
        val remoteInputs = listOf(
            RemoteInput.Builder(KEY_NEW_ITEM_TEXT)
                .setLabel("New item")
                .setAllowFreeFormInput(true)
                .build()
        )

        RemoteInputIntentHelper.putRemoteInputsExtra(intent, remoteInputs)
        textInputLauncher.launch(intent)
    }

    companion object {
        private const val KEY_NEW_ITEM_TEXT = "new_item_text"
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WatchScreen(
    uiState: WatchUiState,
    onClickItem: (String) -> Unit,
    onDeleteItem: (String) -> Unit,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onRefresh: () -> Unit
) {
    // A separate saved scroll position per folder; refreshes keep the same list mounted.
    val savedLists = rememberSaveableStateHolder()
    savedLists.SaveableStateProvider(uiState.currentNodeId ?: "inbox") {
        val columnState = rememberLazyListState()
        val focusRequester = remember { FocusRequester() }
        var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
        val selected = uiState.items.firstOrNull { it.id == selectedId }

        BackHandler(enabled = uiState.canGoBack, onBack = onBack)
        LaunchedEffect(Unit, selectedId) {
            if (selectedId == null) focusRequester.requestFocus()
        }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (uiState.canGoBack) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                    Text(
                        uiState.title,
                        Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        fontSize = 14.sp
                    )
                    IconButton(onClick = onRefresh, enabled = !uiState.refreshing && !uiState.saving) {
                        if (uiState.refreshing || uiState.saving) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh Inbox")
                        }
                    }
                }
                LazyColumn(
                    state = columnState,
                    modifier = Modifier.fillMaxSize()
                        .focusRequester(focusRequester)
                        .rotaryScrollable(
                            behavior = RotaryScrollableDefaults.behavior(columnState),
                            focusRequester = focusRequester
                        )
                        .focusable(),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 76.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    uiState.message?.let { message ->
                        item(key = "error", contentType = "status") {
                            Text(message, color = MaterialTheme.colorScheme.error, fontSize = 12.sp,
                                modifier = Modifier.fillMaxWidth().padding(8.dp))
                        }
                    }
                    if (uiState.loading) {
                        item(key = "loading", contentType = "status") {
                            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(24.dp))
                            }
                        }
                    } else if (uiState.items.isEmpty() && uiState.hasLoaded) {
                        item(key = "empty", contentType = "status") {
                            Text("No items. Tap + to add one.", fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(12.dp))
                        }
                    }
                    items(uiState.items, key = { it.id }, contentType = { "node" }) { item ->
                        Row(
                            Modifier.fillMaxWidth()
                                .background(Color(0xFF242424), RoundedCornerShape(16.dp))
                                .combinedClickable(
                                    onClick = { onClickItem(item.id) },
                                    onLongClick = { selectedId = item.id },
                                    onLongClickLabel = "Read full item or delete"
                                )
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                item.previewText,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = when (item.heading) { 1 -> 17.sp; 2 -> 15.sp; else -> 13.sp },
                                color = dynalistColor(item.color),
                                fontWeight = if (item.hasChildren) FontWeight.Bold else FontWeight.Normal
                            )
                            if (item.hasChildren) Text(" >", color = Color.LightGray)
                        }
                    }
                }
            }
            SmallFloatingActionButton(
                onClick = { if (uiState.hasLoaded && !uiState.saving) onAdd() },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp).size(48.dp),
                containerColor = if (uiState.hasLoaded && !uiState.saving)
                    MaterialTheme.colorScheme.primaryContainer else Color.DarkGray
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add item")
            }
        }
        if (selected != null) {
            Dialog(onDismissRequest = { selectedId = null },
                properties = DialogProperties(usePlatformDefaultWidth = false)) {
                Surface(Modifier.fillMaxSize(), color = Color.Black) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(selected.text, fontSize = 14.sp)
                        Text("Delete removes this item and its children.", fontSize = 12.sp)
                        Button(onClick = { onDeleteItem(selected.id); selectedId = null },
                            enabled = !uiState.saving) { Text("Delete item") }
                        TextButton(onClick = { selectedId = null }) { Text("Cancel") }
                    }
                }
            }
        }
    }
}

private fun dynalistColor(value: Int): Color {
    return when (value) {
        1 -> Color(0xFFFF6B6B)
        2 -> Color(0xFFFFA94D)
        3 -> Color(0xFFFFE066)
        4 -> Color(0xFF69DB7C)
        5 -> Color(0xFF74C0FC)
        6 -> Color(0xFFB197FC)
        else -> Color.White
    }
}
