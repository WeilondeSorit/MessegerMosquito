package com.example.mssgr

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

/** Index zero is the bottom edge. Resizes and streamed text stay anchored
 * there without a scroll command for each keyboard frame or model token. */
@Composable
internal fun ChatScroll(
    id: String,
    list: LazyListState,
    count: Int,
    tailKey: Any?,
    savedPosition: Int,
    onSave: (Int) -> Unit,
    onOlder: () -> Unit = {}
) {
    if (count == 0) return
    val save by rememberUpdatedState(onSave)
    val loadOlder by rememberUpdatedState(onOlder)
    val size by rememberUpdatedState(count)
    val tail by rememberUpdatedState(tailKey)
    var ready by remember(id) { mutableStateOf(false) }

    LaunchedEffect(id, list) {
        snapshotFlow { list.layoutInfo.totalItemsCount }.first { it == size }
        list.scrollToItem(restoreIndex(savedPosition, size))
        ready = true
        var last = tail
        snapshotFlow { tail }.collectLatest { key ->
            if (last == key) return@collectLatest
            last = key
            snapshotFlow { list.layoutInfo.totalItemsCount }.first { it == size }
            if (list.firstVisibleItemIndex <= 4) list.animateScrollToItem(0)
            else list.scrollToItem(0)
        }
    }

    if (ready) {
        fun position() = (size - 1 - list.firstVisibleItemIndex).coerceAtLeast(0)
        LaunchedEffect(id) {
            snapshotFlow {
                val layout = list.layoutInfo
                val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
                if (layout.totalItemsCount == size && lastVisible >= size - 5) size else null
            }.collect { if (it != null) loadOlder() }
        }
        LaunchedEffect(id) {
            snapshotFlow { if (list.isScrollInProgress) null else position() }.collectLatest {
                if (it != null) {
                    delay(300)
                    save(it)
                }
            }
        }
        DisposableEffect(id) { onDispose { save(position()) } }
    }
}

internal fun restoreIndex(saved: Int, count: Int): Int =
    if (saved in 0 until count) count - 1 - saved else 0
