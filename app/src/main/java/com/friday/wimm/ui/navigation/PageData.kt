package com.friday.wimm.ui.navigation

import android.database.SQLException
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

// 每个页面只保留一次成功的结果。切换查询对象时不能把旧数字放在新标题下。
internal class PageData<K, T : Any> {
    private class Entry<K, T>(val key: K, val version: Long, val revision: Int, val result: T)
    private var entry by mutableStateOf<Entry<K, T>?>(null)
    val cachedKey: K? get() = entry?.key
    private var refresh by mutableIntStateOf(0)

    fun retry() {
        refresh++
    }

    @Composable
    fun load(key: K, version: Long, active: Boolean = true, read: (T?) -> T): PageResult<T> {
        val previous = entry
        val matching = previous?.takeIf { it.key == key }
        val requested = refresh
        var failed by remember(this, key, version, requested) { mutableStateOf(false) }
        val visible by rememberUpdatedState(active)
        val current = matching != null && matching.version == version && matching.revision == requested
        // 切走时让已启动的查询完成，回来直接复用。数据变化时取消过期结果的发布。
        LaunchedEffect(this, key, version, requested) {
            if (current) return@LaunchedEffect
            snapshotFlow { visible }.first { it }
            try {
                val reusable = entry?.takeIf { it.version == version && it.revision == requested }?.result
                val result = withContext(Dispatchers.IO) { read(reusable) }
                entry = Entry(key, version, requested, result)
            } catch (_: SQLException) {
                failed = true
            }
        }
        return PageResult(matching?.result, !current && !failed, failed)
    }
}

internal class PageResult<T>(val data: T?, val loading: Boolean, val failed: Boolean)

@Composable
internal fun LoadingView(label: String, modifier: Modifier = Modifier, retry: (() -> Unit)? = null) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        if (retry == null) {
            CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 3.dp)
            Text(label, style = MaterialTheme.typography.bodyMedium)
        } else {
            Text("读取失败，请重试")
            TextButton(onClick = retry) { Text("重新加载") }
        }
    }
}

@Composable
internal fun RefreshStatus(result: PageResult<*>, retry: () -> Unit) {
    if (result.failed) {
        TextButton(onClick = retry) { Text("更新失败，点此重试") }
    } else if (result.loading) {
        CircularProgressIndicator(
            Modifier.padding(horizontal = 8.dp).size(18.dp).semantics { contentDescription = "正在刷新" },
            strokeWidth = 2.dp
        )
    }
}
