package com.tjshea.tube.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tjshea.tube.data.Item
import com.tjshea.tube.data.Paged
import com.tjshea.tube.data.YtRepo
import com.tjshea.tube.playback.Playback
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class HomeVm : ViewModel() {
    var query by mutableStateOf(""); private set
    var inResults by mutableStateOf(false); private set
    var items by mutableStateOf<List<Item.Video>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    var loadingMore by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var suggestions by mutableStateOf<List<String>>(emptyList()); private set
    val grid = LazyGridState()   // kept here so scroll position survives opening a video and coming back

    private var page: Paged<Item>? = null
    private var feed: List<Item.Video> = emptyList()
    private var job: Job? = null
    private var sugJob: Job? = null

    init { loadFeed() }

    fun onQuery(t: String) {
        query = t
        sugJob?.cancel()
        if (t.isBlank()) { suggestions = emptyList(); return }
        sugJob = viewModelScope.launch {
            delay(250)
            suggestions = runCatching { YtRepo.suggestions(t) }.getOrDefault(emptyList())
        }
    }

    fun loadFeed() {
        job?.cancel(); inResults = false; error = null
        if (feed.isNotEmpty()) { items = feed; return }
        loading = true
        job = viewModelScope.launch {
            try {
                var p = runCatching { YtRepo.home() }.getOrNull()
                if (p == null || p.items.none { it is Item.Video }) p = YtRepo.search("trending today")
                page = p; feed = p.items.filterIsInstance<Item.Video>(); items = feed
            } catch (e: Throwable) { error = e.message ?: "Couldn't load" }
            loading = false
        }
    }

    fun submit(q: String) {
        val text = q.trim(); if (text.isEmpty()) return
        query = text; suggestions = emptyList(); inResults = true; error = null; loading = true; items = emptyList()
        job?.cancel()
        job = viewModelScope.launch {
            try { val p = YtRepo.search(text); page = p; items = p.items.filterIsInstance<Item.Video>() }
            catch (e: Throwable) { error = e.message ?: "Search failed" }
            loading = false
        }
    }

    fun more() {
        val p = page ?: return
        if (loading || loadingMore || p.next == null || !inResults) return
        loadingMore = true
        viewModelScope.launch {
            try {
                val n = YtRepo.searchMore(p); page = n
                items = (items + n.items.filterIsInstance<Item.Video>()).distinctBy { it.url }.takeLast(300) // bound memory
            } catch (_: Throwable) { }
            loadingMore = false
        }
    }

    fun back(): Boolean = if (inResults) { query = ""; suggestions = emptyList(); loadFeed(); true } else false
}

@Composable
fun HomeScreen(vm: HomeVm, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    BackHandler(enabled = vm.inResults || focused) { if (focused) focus.clearFocus() else vm.back() }

    Column(modifier.fillMaxSize()) {
        TextField(
            value = vm.query, onValueChange = vm::onQuery, singleLine = true,
            placeholder = { Text("Search YouTube") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = { if (vm.query.isNotEmpty()) IconButton({ vm.onQuery("") }) { Icon(Icons.Filled.Clear, "Clear") } },
            shape = CircleShape,
            colors = TextFieldDefaults.colors(focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); vm.submit(vm.query) }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).onFocusChanged { focused = it.isFocused },
        )
        Box(Modifier.weight(1f)) {
            when {
                vm.loading -> Loading()
                vm.error != null && vm.items.isEmpty() -> ErrorView(vm.error!!, { if (vm.inResults) vm.submit(vm.query) else vm.loadFeed() })
                else -> Feed(vm, onOpen)
            }
            if (focused && vm.suggestions.isNotEmpty()) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    LazyColumn {
                        items(vm.suggestions, key = { it }) { s ->
                            ListItem(headlineContent = { Text(s) }, leadingContent = { Icon(Icons.Filled.Search, null) },
                                modifier = Modifier.clickable { focus.clearFocus(); vm.submit(s) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Feed(vm: HomeVm, onOpen: (String) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 280.dp), state = vm.grid,
        contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize(),
    ) {
        items(vm.items, key = { it.url }, contentType = { "video" }) { v ->
            VideoCard(v, { onOpen(v.url) })
        }
        if (vm.loadingMore) item(span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth().padding(16.dp), androidx.compose.ui.Alignment.Center) { CircularProgressIndicator() }
        }
    }
    // paginate when the last few items come into view
    val last by remember { derivedStateOf { vm.grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 } }
    LaunchedEffect(last, vm.items.size) { if (vm.items.isNotEmpty() && last >= vm.items.size - 6) vm.more() }
}
