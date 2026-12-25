package com.lmline.app

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject

val wallpapers = listOf("الرسومات" to null, "سماوي" to Color(0xFFDCEBFA), "رملي" to Color(0xFFEFE7DE), "أبيض" to Color.White)

@Composable
fun CommunitiesTab(prefs: SharedPreferences, open: (Pair<String, String>) -> Unit) {
    var groups by remember { mutableStateOf(emptyList<JSONObject>()) }
    var creating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        attempt({ error = it }) {
            groups = call(prefs, "/api/v2/chats").items().filter { it.optString("kind") == "group" }
        }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Button({ creating = true }, Modifier.padding(16.dp)) { Text("مجتمع أو مجموعة جديدة") }
            if (error.isNotEmpty()) Text(error, Modifier.padding(16.dp), color = Color.Red)
            if (groups.isEmpty()) Text("لا توجد مجموعات بعد", Modifier.padding(16.dp), color = Color.Gray)
        }
        items(groups, key = { it.getString("id") }) { g ->
            val title = g.getString("title")
            ListItem(modifier = Modifier.clickable { open(g.getString("id") to title) },
                leadingContent = { Avatar(title) }, headlineContent = { Text(title) },
                supportingContent = { Text(preview(g.getString("preview")), maxLines = 1) })
        }
    }
    if (creating) GroupDialog({ creating = false }) { title, members ->
        creating = false
        scope.launch {
            attempt({ error = it }) {
                val r = call(prefs, "/api/v2/groups", JSONObject().put("title", title).put("usernames", org.json.JSONArray(members)))
                open(r.getString("id") to title)
            }
        }
    }
}

@Composable
fun ContactDialog(prefs: SharedPreferences, username: String, close: () -> Unit, dial: (Boolean) -> Unit) {
    var user by remember { mutableStateOf(cached(prefs, "users").find { it.getString("username") == username }) }
    LaunchedEffect(username) {
        attempt({}) { user = loadUsers(prefs).items().find { it.getString("username") == username } }
    }
    AlertDialog(
        onDismissRequest = close,
        text = {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                Avatar(username, 120)
                Text(user?.optString("name") ?: username, fontSize = 22.sp)
                Text("@$username", color = Color.Gray)
                Text(user?.optString("about").orEmpty())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ close(); dial(false) }) { Text("📞 صوتية") }
                    OutlinedButton({ close(); dial(true) }) { Text("📹 فيديو") }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("إغلاق") } }
    )
}

@Composable
fun WallpaperDialog(prefs: SharedPreferences, current: Int, close: () -> Unit, pick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("سمة الدردشة") },
        text = {
            Column {
                wallpapers.forEachIndexed { i, (name, _) ->
                    TextButton({ prefs.edit().putInt("wall", i).apply(); pick(i); close() }) {
                        Text(if (i == current) "✓ $name" else name)
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("إغلاق") } }
    )
}

fun exportChat(context: Context, title: String, messages: List<JSONObject>) {
    val text = messages.joinToString("\n") {
        val who = if (it.getBoolean("mine")) "أنا" else it.optString("sender", title)
        "[${it.getString("created_at").take(16).replace('T', ' ')} UTC] $who: ${preview(it.getString("body"))}"
    }.takeLast(100_000)
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "تصدير الدردشة"))
}
