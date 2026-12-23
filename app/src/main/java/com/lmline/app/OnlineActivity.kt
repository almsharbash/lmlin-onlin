package com.lmline.app

import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.UUID

private val Green = Color(0xFF008069)
private val http = OkHttpClient()

private suspend fun call(prefs: SharedPreferences, path: String, body: JSONObject? = null): JSONObject =
    withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(prefs.getString("url", "")!!.trim().trimEnd('/') + path)
        prefs.getString("token", null)?.let { builder.header("Authorization", "Bearer $it") }
        body?.let { builder.post(it.toString().toRequestBody("application/json".toMediaType())) }
        http.newCall(builder.build()).execute().use { res ->
            val json = JSONObject(res.body!!.string())
            check(res.isSuccessful) { json.optJSONObject("error")?.optString("message") ?: "خطأ ${res.code}" }
            json
        }
    }

private fun JSONObject.items() = getJSONArray("items").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }

private suspend fun attempt(onError: (String) -> Unit, block: suspend () -> Unit) {
    try { block(); onError("") }
    catch (e: CancellationException) { throw e }
    catch (e: Exception) { onError(e.message ?: "تعذر الاتصال") }
}

class OnlineActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("session", MODE_PRIVATE)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Green)) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize()) {
                        var logged by remember { mutableStateOf(prefs.contains("token")) }
                        var chat by remember { mutableStateOf<Pair<String, String>?>(null) }
                        val open = chat
                        when {
                            !logged -> Login(prefs) { logged = true }
                            open == null -> Chats(prefs, { chat = it }) {
                                prefs.edit().remove("token").apply(); logged = false
                            }
                            else -> Chat(prefs, open.first, open.second) { chat = null }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(title: String, action: String, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Green).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = Color.White, fontSize = 22.sp)
        TextButton(onClick = onAction) { Text(action, color = Color.White) }
    }
}

@Composable
private fun Login(prefs: SharedPreferences, done: () -> Unit) {
    var url by remember { mutableStateOf(prefs.getString("url", "http://10.0.2.2:8080")!!) }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun auth(mode: String) = scope.launch {
        attempt({ error = it }) {
            prefs.edit().putString("url", url).remove("token").apply()
            val r = call(prefs, "/auth/$mode", JSONObject().put("username", user).put("password", pass))
            prefs.edit().putString("token", r.getString("token")).apply()
            done()
        }
    }
    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        Text("LM Line", fontSize = 32.sp, color = Green)
        OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("عنوان الخادم") })
        OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text("اسم المستخدم") })
        OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text("كلمة المرور") },
            visualTransformation = PasswordVisualTransformation())
        Button({ auth("login") }, Modifier.fillMaxWidth()) { Text("دخول") }
        OutlinedButton({ auth("register") }, Modifier.fillMaxWidth()) { Text("حساب جديد") }
        Text(error, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun Chats(prefs: SharedPreferences, open: (Pair<String, String>) -> Unit, logout: () -> Unit) {
    var list by remember { mutableStateOf(emptyList<JSONObject>()) }
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        while (true) { attempt({ error = it }) { list = call(prefs, "/api/v2/chats").items() }; delay(3000) }
    }
    Column(Modifier.fillMaxSize()) {
        Header("المحادثات", "خروج", logout)
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(name, { name = it }, Modifier.weight(1f), label = { Text("اسم مستخدم لبدء محادثة") }, singleLine = true)
            TextButton({
                scope.launch {
                    attempt({ error = it }) {
                        val r = call(prefs, "/api/v2/chats", JSONObject().put("username", name))
                        open(r.getString("id") to name.trim())
                    }
                }
            }) { Text("بدء") }
        }
        if (error.isNotEmpty()) Text(error, Modifier.padding(8.dp), color = MaterialTheme.colorScheme.error)
        LazyColumn {
            items(list, key = { it.getString("id") }) { c ->
                ListItem(
                    modifier = Modifier.clickable { open(c.getString("id") to c.getString("title")) },
                    headlineContent = { Text(c.getString("title")) },
                    supportingContent = { Text(c.getString("preview"), maxLines = 1) },
                    trailingContent = { if (c.getInt("unread") > 0) Badge(containerColor = Green) { Text("${c.getInt("unread")}") } }
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun Chat(prefs: SharedPreferences, id: String, title: String, back: () -> Unit) {
    var messages by remember { mutableStateOf(emptyList<JSONObject>()) }
    var draft by remember { mutableStateOf("") }
    var clientId by remember { mutableStateOf(UUID.randomUUID().toString()) }
    var error by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val state = rememberLazyListState()
    BackHandler(onBack = back)
    LaunchedEffect(id) {
        while (true) { attempt({ error = it }) { messages = call(prefs, "/api/v2/chats/$id/messages").items() }; delay(2000) }
    }
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) state.scrollToItem(messages.lastIndex) }
    Column(Modifier.fillMaxSize().background(Color(0xFFEFE7DE)).imePadding()) {
        Header(title, "رجوع", back)
        LazyColumn(Modifier.weight(1f).padding(horizontal = 8.dp), state) {
            items(messages, key = { it.getString("id") }) { m ->
                val mine = m.getBoolean("mine")
                Box(Modifier.fillMaxWidth().padding(vertical = 3.dp), if (mine) Alignment.CenterStart else Alignment.CenterEnd) {
                    Column(Modifier.widthIn(max = 290.dp)
                        .background(if (mine) Color(0xFFD9FDD3) else Color.White, RoundedCornerShape(10.dp)).padding(10.dp)) {
                        Text(m.getString("body"))
                        if (mine) {
                            val status = m.getInt("status")
                            Text(if (status == 0) "✓" else "✓✓", fontSize = 12.sp,
                                color = if (status == 2) Color(0xFF2196F3) else Color.Gray)
                        }
                    }
                }
            }
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(draft, { draft = it.take(10000); clientId = UUID.randomUUID().toString() },
                Modifier.weight(1f), placeholder = { Text("مراسلة") }, maxLines = 4)
            Button({
                sending = true
                val text = draft
                val messageId = clientId
                scope.launch {
                    attempt({ error = it }) {
                        call(prefs, "/api/v1/conversations/$id/messages",
                            JSONObject().put("clientMessageId", messageId).put("body", text))
                        if (draft == text) { draft = ""; clientId = UUID.randomUUID().toString() }
                    }
                    sending = false
                }
            }, enabled = draft.isNotBlank() && !sending) { Text("إرسال") }
        }
    }
}
