package com.lmline.app

import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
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
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Green, background = Color.White, surface = Color.White)) {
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

private fun clock(iso: String): String = runCatching {
    val input = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    SimpleDateFormat("h:mm a", Locale.getDefault()).format(input.parse(iso)!!)
}.getOrDefault("")

@Composable
private fun soon(): () -> Unit {
    val context = LocalContext.current
    return { Toast.makeText(context, "قريباً", Toast.LENGTH_SHORT).show() }
}

@Composable
private fun Tool(icon: ImageVector, label: String, tint: Color = Color.White, onClick: () -> Unit) {
    IconButton(onClick) { Icon(icon, label, tint = tint) }
}

@Composable
private fun Avatar(name: String, size: Int = 50) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(Color(0xFFCFD8DC)), Alignment.Center) {
        Text(name.take(1).uppercase(), color = Color.White, fontSize = (size / 2).sp)
    }
}

@Composable
private fun Bar(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().background(Green).statusBarsPadding().height(60.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
private fun Login(prefs: SharedPreferences, done: () -> Unit) {
    var url by remember { mutableStateOf(prefs.getString("url", "https://")!!) }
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
    Column(Modifier.fillMaxSize()) {
        Bar { Text("LM Line", Modifier.padding(start = 12.dp), color = Color.White, fontSize = 22.sp) }
        Column(Modifier.weight(1f).padding(24.dp).imePadding(), Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
            OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("عنوان الخادم") }, singleLine = true)
            OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text("اسم المستخدم") }, singleLine = true)
            OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text("كلمة المرور") },
                singleLine = true, visualTransformation = PasswordVisualTransformation())
            Button({ auth("login") }, Modifier.fillMaxWidth()) { Text("دخول") }
            OutlinedButton({ auth("register") }, Modifier.fillMaxWidth()) { Text("حساب جديد") }
            Text(error, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun Chats(prefs: SharedPreferences, open: (Pair<String, String>) -> Unit, logout: () -> Unit) {
    var list by remember { mutableStateOf(emptyList<JSONObject>()) }
    var query by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val later = soon()
    LaunchedEffect(Unit) {
        while (true) { attempt({ error = it }) { list = call(prefs, "/api/v2/chats").items() }; delay(3000) }
    }
    Column(Modifier.fillMaxSize()) {
        Bar {
            val q = query
            if (q == null) {
                Text("LM Line", Modifier.weight(1f).padding(start = 12.dp), color = Color.White, fontSize = 22.sp)
                Tool(Icons.Default.PhotoCamera, "الكاميرا", onClick = later)
                Tool(Icons.Default.Search, "بحث") { query = "" }
                Box {
                    Tool(Icons.Default.MoreVert, "المزيد") { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("محادثة جديدة") }, { menu = false; adding = true })
                        DropdownMenuItem({ Text("تسجيل الخروج") }, { menu = false; logout() })
                    }
                }
            } else {
                Tool(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") { query = null }
                TextField(q, { query = it }, Modifier.weight(1f), placeholder = { Text("بحث") }, singleLine = true)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (tab == 0) {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(list.filter { it.getString("title").contains(query.orEmpty(), true) }, key = { it.getString("id") }) { c ->
                        val title = c.getString("title")
                        val unread = c.getInt("unread")
                        Row(Modifier.fillMaxWidth().clickable { open(c.getString("id") to title) }.padding(16.dp, 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Avatar(title)
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(title, fontSize = 17.sp)
                                Text(c.getString("preview"), color = Color.Gray, maxLines = 1)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(clock(c.optString("time")), color = if (unread > 0) Green else Color.Gray, fontSize = 12.sp)
                                if (unread > 0) Badge(containerColor = Green, contentColor = Color.White) { Text("$unread") }
                            }
                        }
                    }
                }
                FloatingActionButton({ adding = true }, Modifier.align(Alignment.BottomEnd).padding(16.dp),
                    containerColor = Green, contentColor = Color.White) { Icon(Icons.AutoMirrored.Filled.Chat, "محادثة جديدة") }
            } else Text("قريباً", Modifier.align(Alignment.Center), color = Color.Gray)
            if (error.isNotEmpty()) Text(error, Modifier.align(Alignment.BottomCenter).padding(8.dp), color = Color.Red)
        }
        NavigationBar(containerColor = Color.White) {
            listOf("الدردشات" to Icons.AutoMirrored.Filled.Chat, "المستجدات" to Icons.Default.DonutLarge,
                "المجتمعات" to Icons.Default.Groups, "المكالمات" to Icons.Default.Call).forEachIndexed { i, item ->
                NavigationBarItem(tab == i, { tab = i }, { Icon(item.second, null) }, label = { Text(item.first) })
            }
        }
    }
    if (adding) AlertDialog(
        onDismissRequest = { adding = false },
        title = { Text("محادثة جديدة") },
        text = { OutlinedTextField(name, { name = it }, label = { Text("اسم المستخدم") }, singleLine = true) },
        confirmButton = {
            TextButton({
                scope.launch {
                    attempt({ error = it; if (it.isNotEmpty()) adding = false }) {
                        val r = call(prefs, "/api/v2/chats", JSONObject().put("username", name))
                        open(r.getString("id") to name.trim())
                    }
                }
            }) { Text("بدء") }
        }
    )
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
    val later = soon()
    BackHandler(onBack = back)
    LaunchedEffect(id) {
        while (true) { attempt({ error = it }) { messages = call(prefs, "/api/v2/chats/$id/messages").items() }; delay(2000) }
    }
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) state.scrollToItem(messages.lastIndex) }
    fun send() {
        if (draft.isBlank()) { later(); return }
        if (sending) return
        sending = true
        val text = draft
        val messageId = clientId
        scope.launch {
            attempt({ error = it }) {
                call(prefs, "/api/v1/conversations/$id/messages", JSONObject().put("clientMessageId", messageId).put("body", text))
                if (draft == text) { draft = ""; clientId = UUID.randomUUID().toString() }
            }
            sending = false
        }
    }
    Column(Modifier.fillMaxSize()) {
        Bar {
            Tool(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", onClick = back)
            Avatar(title, 38)
            Text(title, Modifier.weight(1f).padding(horizontal = 10.dp), color = Color.White, fontSize = 19.sp, maxLines = 1)
            Tool(Icons.Default.Videocam, "مكالمة فيديو", onClick = later)
            Tool(Icons.Default.Call, "مكالمة صوتية", onClick = later)
            Tool(Icons.Default.MoreVert, "المزيد", onClick = later)
        }
        Box(Modifier.weight(1f)) {
            Image(painterResource(R.drawable.chat_bg), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
                LazyColumn(Modifier.weight(1f).padding(horizontal = 10.dp), state) {
                    items(messages, key = { it.getString("id") }) { m ->
                        val mine = m.getBoolean("mine")
                        Box(Modifier.fillMaxWidth().padding(vertical = 2.dp), if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
                            Column(Modifier.widthIn(max = 300.dp)
                                .background(if (mine) Color(0xFFD9FDD3) else Color.White, RoundedCornerShape(10.dp))
                                .padding(10.dp, 5.dp), horizontalAlignment = Alignment.End) {
                                Text(m.getString("body"), fontSize = 16.sp)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(clock(m.getString("created_at")), color = Color.Gray, fontSize = 11.sp)
                                    if (mine) Icon(
                                        if (m.getInt("status") == 0) Icons.Default.Done else Icons.Default.DoneAll, null,
                                        Modifier.padding(start = 3.dp).size(16.dp),
                                        tint = if (m.getInt("status") == 2) Color(0xFF34B7F1) else Color.Gray)
                                }
                            }
                        }
                    }
                }
                if (error.isNotEmpty()) Text(error, color = Color.Red)
                Row(Modifier.padding(6.dp), verticalAlignment = Alignment.Bottom) {
                    TextField(draft, { draft = it.take(10000); clientId = UUID.randomUUID().toString() },
                        Modifier.weight(1f), placeholder = { Text("مراسلة") }, maxLines = 5, shape = RoundedCornerShape(26.dp),
                        leadingIcon = { Tool(Icons.Default.EmojiEmotions, "إيموجي", Color.Gray, later) },
                        trailingIcon = {
                            Row {
                                Tool(Icons.Default.AttachFile, "إرفاق", Color.Gray, later)
                                if (draft.isEmpty()) Tool(Icons.Default.PhotoCamera, "الكاميرا", Color.Gray, later)
                            }
                        },
                        colors = TextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                    Box(Modifier.padding(start = 6.dp).size(52.dp).clip(CircleShape).background(Green).clickable { send() }, Alignment.Center) {
                        Icon(if (draft.isBlank()) Icons.Default.Mic else Icons.AutoMirrored.Filled.Send,
                            if (draft.isBlank()) "تسجيل صوتي" else "إرسال", tint = Color.White)
                    }
                }
            }
        }
    }
}
