package com.lmline.app

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun CallsTab(prefs: SharedPreferences) {
    var list by remember { mutableStateOf(cached(prefs, "calls")) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val handler = LocalUriHandler.current
    LaunchedEffect(Unit) {
        while (true) {
            attempt({ error = it }) { val r = call(prefs, "/api/v2/calls"); saveCache(prefs, "calls", r); list = r.items() }
            delay(15000)
        }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            if (error.isNotEmpty()) Text(error, Modifier.padding(16.dp), color = Color.Red)
            if (list.isEmpty()) Text("لا توجد مكالمات بعد", Modifier.padding(16.dp), color = Color.Gray)
        }
        items(list, key = { it.getString("id") }) { c ->
            val video = c.getBoolean("video")
            val title = c.getString("title")
            ListItem(
                leadingContent = { Avatar(title) },
                headlineContent = { Text(title) },
                supportingContent = { Text((if (c.getBoolean("mine")) "↗ صادرة · " else "↙ واردة · ") + clock(c.getString("created_at"))) },
                trailingContent = {
                    Tool(if (video) Icons.Filled.Videocam else Icons.Filled.Call, "اتصال", Green) {
                        scope.launch {
                            attempt({ error = it }) {
                                val room = call(prefs, "/api/v2/chats/${c.getString("chat")}/call", JSONObject().put("video", video)).getString("room")
                                handler.openUri(prefs.getString("url", "")!!.trim().trimEnd('/') + "/call/$room?video=${if (video) 1 else 0}")
                            }
                        }
                    }
                }
            )
        }
    }
}

@Composable
fun MediaDialog(messages: List<JSONObject>, close: () -> Unit, attachment: @Composable (String) -> Unit) {
    val handler = LocalUriHandler.current
    val files = messages.map { it.getString("body") }.filter { it.startsWith("📎|") }.reversed()
    val links = messages.flatMap { m -> Regex("""https?://\S+""").findAll(m.getString("body")).map { it.value }.toList() }.reversed()
    AlertDialog(
        onDismissRequest = close,
        title = { Text("الوسائط والروابط والملفات") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (files.isEmpty() && links.isEmpty()) item { Text("لا يوجد محتوى") }
                items(files) { attachment(it) }
                items(links) { link -> TextButton({ runCatching { handler.openUri(link) } }) { Text(link, maxLines = 2) } }
            }
        },
        confirmButton = { TextButton(close) { Text("إغلاق") } }
    )
}
