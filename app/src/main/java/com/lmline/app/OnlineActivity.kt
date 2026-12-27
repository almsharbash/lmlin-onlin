package com.lmline.app

import android.content.SharedPreferences
import android.Manifest
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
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

val Green = Color(0xFF1565C0)
private val http = OkHttpClient.Builder()
    .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS).writeTimeout(60, java.util.concurrent.TimeUnit.SECONDS).build()

suspend fun call(prefs: SharedPreferences, path: String, body: JSONObject? = null): JSONObject =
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

fun JSONObject.items() = getJSONArray("items").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }

suspend fun attempt(onError: (String) -> Unit, block: suspend () -> Unit) {
    try { block(); onError("") }
    catch (e: CancellationException) { throw e }
    catch (e: Exception) { onError(e.message ?: "تعذر الاتصال") }
}

class OnlineActivity : ComponentActivity() {
    private var stoppedAt = 0L
    override fun onStart() {
        super.onStart()
        appVisible = true
        if (stoppedAt > 0 && System.currentTimeMillis() - stoppedAt > 60_000 &&
            getSharedPreferences("session", MODE_PRIVATE).contains("pin")) appLocked.value = true
    }
    override fun onStop() { appVisible = false; stoppedAt = System.currentTimeMillis(); super.onStop() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("session", MODE_PRIVATE)
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
        if (savedInstanceState == null) appLocked.value = prefs.contains("pin")
        darkTheme.value = prefs.getBoolean("dark", false)
        setContent {
            MaterialTheme(colorScheme = if (darkTheme.value) darkColorScheme(primary = Color(0xFF64A9F0), secondaryContainer = Color(0xFF14416B))
                else lightColorScheme(primary = Green, background = Color.White, secondaryContainer = Color(0xFFD6E9FF), surface = Color.White)) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize()) {
                        var logged by remember { mutableStateOf(prefs.contains("token")) }
                        var chat by remember { mutableStateOf<Pair<String, String>?>(null) }
                        val open = chat
                        val ask = androidx.activity.compose.rememberLauncherForActivityResult(
                            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {}
                        LaunchedEffect(logged) {
                            val service = android.content.Intent(this@OnlineActivity, NotifyService::class.java)
                            if (logged) {
                                if (android.os.Build.VERSION.SDK_INT >= 33) ask.launch("android.permission.POST_NOTIFICATIONS")
                                val push = try { registerPush(prefs) } catch (e: CancellationException) { throw e } catch (e: Exception) { false }
                                if (push) stopService(service)
                                else runCatching { androidx.core.content.ContextCompat.startForegroundService(this@OnlineActivity, service) }
                            } else {
                                com.google.firebase.messaging.FirebaseMessaging.getInstance().deleteToken()
                                stopService(service)
                            }
                        }
                        when {
                            !logged -> Login(prefs) { logged = true }
                            open == null -> Chats(prefs, { chat = it }) {
                                prefs.edit().remove("token").apply(); clearCache(prefs); logged = false
                            }
                            else -> Chat(prefs, open.first, open.second) { chat = null }
                        }
                        if (logged && appLocked.value) LockScreen(prefs) {
                            prefs.edit().remove("token").remove("pin").apply(); clearCache(prefs)
                            appLocked.value = false; chat = null; logged = false
                        }
                    }
                }
            }
        }
    }
}

fun clock(iso: String): String = runCatching {
    val input = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    SimpleDateFormat("h:mm a", Locale.getDefault()).format(input.parse(iso)!!)
}.getOrDefault("")

@Composable
fun soon(): () -> Unit {
    val context = LocalContext.current
    return { Toast.makeText(context, "قريباً", Toast.LENGTH_SHORT).show() }
}

@Composable
fun Tool(icon: ImageVector, label: String, tint: Color = Color.White, onClick: () -> Unit) {
    IconButton(onClick) { Icon(icon, label, tint = tint) }
}

@Composable
fun Avatar(name: String, size: Int = 50) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(Color(0xFFCFD8DC)), Alignment.Center) {
        val photo = avatars[name]
        if (photo != null) Image(photo, name, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        else Text(name.take(1).uppercase(), color = Color.White, fontSize = (size / 2).sp)
    }
}

@Composable
fun Bar(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().background(Green).statusBarsPadding().height(60.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
private fun Login(prefs: SharedPreferences, done: () -> Unit) {
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun submit() = scope.launch {
        attempt({ error = it }) {
            prefs.edit().putString("url", SERVER).remove("token").apply()
            clearCache(prefs)
            val body = JSONObject().put("username", user).put("password", pass).put("name", name).put("invite", invite)
            val r = call(prefs, if (creating) "/auth/register" else "/auth/login", body)
            prefs.edit().putString("token", r.getString("token")).apply()
            done()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Bar { Text("LM Line", Modifier.padding(start = 12.dp), color = Color.White, fontSize = 22.sp) }
        Column(Modifier.weight(1f).navigationBarsPadding().imePadding().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(24.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
            if (creating) OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("الاسم (بأي لغة)") }, singleLine = true)
            OutlinedTextField(user, { user = it.take(30) }, Modifier.fillMaxWidth(), label = { Text("اسم المستخدم أو رقم الهاتف") }, singleLine = true)
            OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text("كلمة المرور (8 أحرف على الأقل)") },
                singleLine = true, visualTransformation = PasswordVisualTransformation())
            if (creating) OutlinedTextField(invite, { invite = it }, Modifier.fillMaxWidth(), label = { Text("رمز الدعوة") }, singleLine = true)
            Button({ submit() }, Modifier.fillMaxWidth()) { Text(if (creating) "إنشاء الحساب" else "دخول") }
            TextButton({ creating = !creating; error = "" }, Modifier.fillMaxWidth()) { Text(if (creating) "لدي حساب" else "حساب جديد") }
            Text(error, color = MaterialTheme.colorScheme.error)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Chats(prefs: SharedPreferences, open: (Pair<String, String>) -> Unit, logout: () -> Unit) {
    var list by remember { mutableStateOf(cached(prefs, "chats")) }
    var query by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var grouping by remember { mutableStateOf(false) }
    var showStars by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    var pinned by remember { mutableStateOf(prefs.getStringSet("pinned", emptySet())!!.toSet()) }
    var muted by remember { mutableStateOf(prefs.getStringSet("muted", emptySet())!!.toSet()) }
    var archived by remember { mutableStateOf(prefs.getStringSet("archived", emptySet())!!.toSet()) }
    var showArchived by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val later = soon()
    LaunchedEffect(Unit) {
        while (true) { attempt({ error = it }) { val r = call(prefs, "/api/v2/chats"); saveCache(prefs, "chats", r); list = r.items() }; delay(3000) }
    }
    LaunchedEffect(Unit) { attempt({}) { loadUsers(prefs) } }
    if (page == "contacts") { ContactsPage(prefs, { page = null }, open); return }
    if (page == "settings") { SettingsPage(prefs, { page = null }, logout); return }
    Column(Modifier.fillMaxSize()) {
        Bar {
            val q = query
            if (q == null) {
                Text("LM Line", Modifier.weight(1f).padding(start = 12.dp), color = Color.White, fontSize = 22.sp)
                Tool(Icons.Default.Search, "بحث") { query = "" }
                Box {
                    Tool(Icons.Default.MoreVert, "المزيد") { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("محادثة جديدة") }, { menu = false; adding = true })
                        DropdownMenuItem({ Text("مجموعة جديدة") }, { menu = false; grouping = true })
                        DropdownMenuItem({ Text(if (showArchived) "العودة للدردشات" else "المؤرشفة") }, { menu = false; tab = 0; showArchived = !showArchived })
                        DropdownMenuItem({ Text("الرسائل المميزة") }, { menu = false; showStars = true })
                        DropdownMenuItem({ Text("دعوة") }, { menu = false; scope.launch { attempt({ error = it }) { shareInvite(context, prefs) } } })
                        DropdownMenuItem({ Text("مشاركة التطبيق") }, { menu = false; scope.launch { attempt({ error = it }) { shareApp(context) } } })
                        DropdownMenuItem({ Text("الإعدادات") }, { menu = false; page = "settings" })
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
                    items(list.filter { it.getString("title").contains(query.orEmpty(), true) }.filter { (it.getString("id") in archived) == showArchived }.sortedByDescending { it.getString("id") in pinned }, key = { it.getString("id") }) { c ->
                        val title = c.getString("title")
                        val unread = c.getInt("unread")
                        Row(Modifier.fillMaxWidth().combinedClickable(onClick = { open(c.getString("id") to title) }, onLongClick = { selected = c.getString("id") }).padding(16.dp, 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Avatar(title)
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(title + (if (c.getString("id") in pinned) " 📌" else "") + (if (c.getString("id") in muted) " 🔇" else ""), fontSize = 17.sp)
                                Text(preview(c.getString("preview")), color = Color.Gray, maxLines = 1)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(clock(c.optString("time")), color = if (unread > 0) Green else Color.Gray, fontSize = 12.sp)
                                if (unread > 0) Badge(containerColor = Green, contentColor = Color.White) { Text("$unread") }
                            }
                        }
                    }
                }
                FloatingActionButton({ page = "contacts" }, Modifier.align(Alignment.BottomEnd).padding(16.dp),
                    containerColor = Green, contentColor = Color.White) { Icon(Icons.AutoMirrored.Filled.Chat, "محادثة جديدة") }
            } else if (tab == 1) StatusTab(prefs)
            else if (tab == 3) CallsTab(prefs)
            else if (tab == 2) CommunitiesTab(prefs, open)
            else Text("قريباً", Modifier.align(Alignment.Center), color = Color.Gray)
            if (error.isNotEmpty()) Text(error, Modifier.align(Alignment.BottomCenter).padding(8.dp), color = Color.Red)
        }
        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
            listOf("الدردشات" to Icons.AutoMirrored.Filled.Chat, "المستجدات" to Icons.Default.DonutLarge,
                "المجتمعات" to Icons.Default.Groups, "المكالمات" to Icons.Default.Call).forEachIndexed { i, item ->
                NavigationBarItem(tab == i, { tab = i }, { Icon(item.second, null) }, label = { Text(item.first) })
            }
        }
    }
    selected?.let { chat ->
        fun toggle(key: String, set: Set<String>): Set<String> {
            val next = if (chat in set) set - chat else set + chat
            prefs.edit().putStringSet(key, next).apply()
            selected = null
            return next
        }
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("خيارات المحادثة") },
            text = {
                Column {
                    TextButton({ pinned = toggle("pinned", pinned) }) { Text(if (chat in pinned) "إلغاء التثبيت" else "تثبيت") }
                    TextButton({ muted = toggle("muted", muted) }) { Text(if (chat in muted) "إلغاء الكتم" else "كتم الإشعارات") }
                }
            },
            confirmButton = { TextButton({ selected = null }) { Text("إغلاق") } },
            dismissButton = { TextButton({ archived = toggle("archived", archived) }) { Text(if (chat in archived) "إلغاء الأرشفة" else "أرشفة") } }
        )
    }
    if (showStars) StarredDialog(prefs) { showStars = false }
    if (grouping) GroupDialog({ grouping = false }) { title, members ->
        grouping = false
        scope.launch {
            attempt({ error = it }) {
                val r = call(prefs, "/api/v2/groups", JSONObject().put("title", title).put("usernames", org.json.JSONArray(members)))
                open(r.getString("id") to title)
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
    var messages by remember { mutableStateOf(cached(prefs, "msg_$id")) }
    var draft by remember { mutableStateOf("") }
    var clientId by remember { mutableStateOf(UUID.randomUUID().toString()) }
    var error by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val state = rememberLazyListState()
    val context = LocalContext.current
    val later = soon()
    var subtitle by remember { mutableStateOf("") }
    var group by remember { mutableStateOf(false) }
    var reply by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(false) }
    var queue by remember { mutableStateOf(cached(prefs, "out_$id")) }
    var timer by remember { mutableIntStateOf(0) }
    var timing by remember { mutableStateOf(false) }
    fun keep(list: List<JSONObject>) { queue = list; saveCache(prefs, "out_$id", JSONObject().put("items", org.json.JSONArray(list))) }
    var contact by remember { mutableStateOf(false) }
    var theming by remember { mutableStateOf(false) }
    var newGroup by remember { mutableStateOf(false) }
    var wall by remember { mutableIntStateOf(prefs.getInt("wall", 0)) }
    var starred by remember { mutableStateOf(stars(prefs).map { it.getString("id") }.toSet()) }
    var pinned by remember { mutableStateOf<JSONObject?>(null) }
    var details by remember { mutableStateOf<List<JSONObject>?>(null) }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    fun sendText(text: String) {
        scope.launch {
            attempt({ error = it }) {
                call(prefs, "/api/v1/conversations/$id/messages", JSONObject().put("clientMessageId", UUID.randomUUID().toString()).put("body", text))
            }
        }
    }
    var cleared by remember { mutableStateOf(prefs.getString("cleared_$id", "")!!) }
    var gallery by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(prefs.getStringSet("muted", emptySet())!!.toSet()) }
    val shown = (search?.let { q -> messages.filter { it.getString("body").contains(q, true) } } ?: messages)
        .filter { it.getString("created_at") > cleared }
    var lastTyping by remember { mutableLongStateOf(0L) }
    var forward by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf(false) }
    var blocked by remember { mutableStateOf(false) }
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    var editing by remember { mutableStateOf<String?>(null) }
    var emoji by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var photo by remember { mutableStateOf<Uri?>(null) }
    val voice = File(context.cacheDir, "voice.m4a")
    fun upload(load: () -> Triple<String, String, ByteArray>) = scope.launch {
        sending = true
        attempt({ error = it }) {
            val body = withContext(Dispatchers.IO) {
                val (name, mime, bytes) = load()
                check(bytes.size <= 5_000_000) { "الملف أكبر من 5 ميغابايت" }
                JSONObject().put("name", name).put("mime", mime).put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
                    .put("clientMessageId", UUID.randomUUID().toString())
            }
            call(prefs, "/api/v2/chats/$id/files", body)
        }
        sending = false
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) upload { readAttachment(context, uri) }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = photo
        if (ok && uri != null) upload { readAttachment(context, uri) }
    }
    fun takePhoto() {
        val uri = shareUri(context, File(context.cacheDir, "camera.jpg"))
        photo = uri
        camera.launch(uri)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { runCatching {
            @Suppress("DEPRECATION")
            val r = MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setOutputFile(voice.absolutePath)
            r.prepare()
            r.start()
            recorder = r
        }.onFailure { error = "تعذر التسجيل" }
        } else { error = "اسمح بالميكروفون من إعدادات التطبيق" }
    }
    fun stopRecording(send: Boolean) {
        val r = recorder ?: return
        val ok = runCatching { r.stop() }.isSuccess
        r.release()
        recorder = null
        if (send && ok) upload { Triple("voice.m4a", "audio/mp4", voice.readBytes()) }
    }
    DisposableEffect(Unit) { onDispose { recorder?.release() } }
    BackHandler(onBack = back)
    LaunchedEffect(id) {
        while (true) { attempt({ error = it }) { 
            for (item in queue.toList()) {
                try { call(prefs, "/api/v1/conversations/$id/messages", item) }
                catch (e: java.io.IOException) { break }
                catch (e: IllegalStateException) { }
                keep(queue.filter { it.getString("clientMessageId") != item.getString("clientMessageId") })
            }
            val r = call(prefs, "/api/v2/chats/$id/messages")
            timer = r.optInt("timer")
            pinned = r.optJSONObject("pinned")
            messages = r.items()
            saveCache(prefs, "msg_$id", r)
            group = r.optBoolean("group")
            blocked = r.optBoolean("blocked")
            val typing = r.optString("typing")
            subtitle = if (typing.isNotEmpty()) "$typing يكتب الآن…" else if (group) r.optString("members") else if (r.optBoolean("online")) "متصل الآن"
                else clock(r.optString("lastSeen")).let { if (it.isEmpty()) "" else "آخر ظهور $it" } }; delay(2000) }
    }
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) state.scrollToItem(messages.lastIndex) }
    fun send() {
        if (recorder != null) { stopRecording(true); return }
        if (draft.isBlank()) { if (!sending) permission.launch(Manifest.permission.RECORD_AUDIO); return }
        if (sending) return
        sending = true
        val typed = draft
        val edit = editing
        if (edit != null) {
            scope.launch {
                attempt({ error = it }) {
                    call(prefs, "/api/v2/messages/$edit/edit", JSONObject().put("body", typed))
                    editing = null; draft = ""
                }
                sending = false
            }
            return
        }
        val quoted = reply
        val text = if (quoted != null) "↩$quoted$REPLY_MARK\n${typed.take(9800)}" else typed
        val messageId = clientId
        scope.launch {
            attempt({ error = it }) {
                val outgoing = JSONObject().put("clientMessageId", messageId).put("body", text)
                try { call(prefs, "/api/v1/conversations/$id/messages", outgoing) }
                catch (e: java.io.IOException) { keep(queue + outgoing) }
                if (draft == typed) { draft = ""; reply = null; clientId = UUID.randomUUID().toString() }
            }
            sending = false
        }
    }
    if (gallery) MediaDialog(shown, { gallery = false }) { Attachment(prefs, it) }
    if (timing) AlertDialog(
        onDismissRequest = { timing = false },
        title = { Text("اختفاء الرسائل الجديدة بعد") },
        text = {
            Column {
                listOf("إيقاف" to 0, "24 ساعة" to 86400, "7 أيام" to 604800).forEach { (label, seconds) ->
                    TextButton({
                        timing = false
                        scope.launch {
                            attempt({ error = it }) {
                                call(prefs, "/api/v2/chats/$id/timer", JSONObject().put("seconds", seconds)); timer = seconds
                            }
                        }
                    }) { Text(if (timer == seconds) "✓ $label" else label) }
                }
            }
        },
        confirmButton = { TextButton({ timing = false }) { Text("إغلاق") } }
    )
    details?.let { list -> InfoDialog(list) { details = null } }
    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false },
        title = { Text("مسح الدردشة من هذا الهاتف؟") },
        confirmButton = {
            TextButton({
                cleared = messages.lastOrNull()?.getString("created_at") ?: cleared
                prefs.edit().putString("cleared_$id", cleared).apply()
                clearing = false
            }) { Text("مسح") }
        },
        dismissButton = { TextButton({ clearing = false }) { Text("إلغاء") } }
    )
    if (info) GroupInfoDialog(prefs, id, { info = false }) { info = false; back() }
    forward?.let { mid ->
        ForwardDialog(cached(prefs, "chats"), { forward = null }) { target ->
            forward = null
            scope.launch {
                attempt({ error = it }) { mid.split(",").forEach { call(prefs, "/api/v2/messages/$it/forward", JSONObject().put("chatId", target)) } }
            }
        }
    }
    fun startCall(video: Boolean) = scope.launch {
        attempt({ error = it }) {
            val room = call(prefs, "/api/v2/chats/$id/call", JSONObject().put("video", video)).getString("room")
            uriHandler.openUri(prefs.getString("url", "")!!.trim().trimEnd('/') + "/call/$room?video=${if (video) 1 else 0}")
        }
    }
    if (contact) ContactDialog(prefs, title, { contact = false }) { startCall(it) }
    if (theming) WallpaperDialog(prefs, wall, { theming = false }) { wall = it }
    if (newGroup) GroupDialog({ newGroup = false }) { name, members ->
        newGroup = false
        scope.launch {
            attempt({ error = it }) {
                call(prefs, "/api/v2/groups", JSONObject().put("title", name).put("usernames", org.json.JSONArray(members)))
                back()
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Bar {
            Tool(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", onClick = back)
            Avatar(title, 38)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                val q = search
                if (q != null) TextField(q, { search = it }, Modifier.fillMaxWidth(), placeholder = { Text("بحث") }, singleLine = true)
                else {
                    Text(title, color = Color.White, fontSize = 18.sp, maxLines = 1)
                    if (subtitle.isNotEmpty()) Text(subtitle, color = Color.White, fontSize = 12.sp, maxLines = 1)
                }
            }
            Tool(Icons.Default.Videocam, "مكالمة فيديو") { startCall(true) }
            Tool(Icons.Default.Call, "مكالمة صوتية") { startCall(false) }
            Box {
                Tool(Icons.Default.MoreVert, "المزيد") { more = true }
                DropdownMenu(more, { more = false }) {
                    if (group) DropdownMenuItem({ Text("معلومات المجموعة") }, { more = false; info = true })
                    else DropdownMenuItem({ Text(if (blocked) "إلغاء الحظر" else "حظر") }, {
                        more = false
                        scope.launch {
                            attempt({ error = it }) {
                                blocked = call(prefs, "/api/v2/chats/$id/block", JSONObject().put("blocked", !blocked)).getBoolean("blocked")
                            }
                        }
                    })
                    DropdownMenuItem({ Text("مجموعة جديدة") }, { more = false; newGroup = true })
                    if (!group) DropdownMenuItem({ Text("عرض جهة الاتصال") }, { more = false; contact = true })
                    DropdownMenuItem({ Text("سمة الدردشة") }, { more = false; theming = true })
                    DropdownMenuItem({ Text("تصدير الدردشة") }, { more = false; exportChat(context, title, shown) })
                    DropdownMenuItem({ Text("الوسائط والروابط والملفات") }, { more = false; gallery = true })
                    DropdownMenuItem({ Text(if (id in muted) "إلغاء كتم الإشعارات" else "كتم الإشعارات") }, {
                        more = false
                        muted = if (id in muted) muted - id else muted + id
                        prefs.edit().putStringSet("muted", muted).apply()
                    })
                    DropdownMenuItem({ Text(if (timer > 0) "الرسائل ذاتية الاختفاء ⏱" else "الرسائل ذاتية الاختفاء") }, { more = false; timing = true })
                    DropdownMenuItem({ Text("مسح محتوى الدردشة") }, { more = false; clearing = true })
                    DropdownMenuItem({ Text(if (search == null) "بحث" else "إغلاق البحث") },
                        { more = false; search = if (search == null) "" else null })
                }
            }
        }
        Box(Modifier.weight(1f)) {
            val solid = wallpapers.getOrNull(wall)?.second
            if (solid != null && !darkTheme.value) Box(Modifier.matchParentSize().background(solid))
            else Image(painterResource(R.drawable.chat_bg), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = if (darkTheme.value) 0.12f else 1f)
            Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
                LazyColumn(Modifier.weight(1f).padding(horizontal = 10.dp), state) {
                    items(shown, key = { it.getString("id") }) { m ->
                        MessageBubble(m, group, (if (pinned?.optString("id") == m.getString("id")) "📌 " else "") + clock(m.getString("created_at")),
                            onReply = { reply = it; clientId = UUID.randomUUID().toString() },
                            onEdit = { editing = m.getString("id"); reply = null; draft = it },
                            onReact = { e ->
                                scope.launch {
                                    attempt({ error = it }) { call(prefs, "/api/v2/messages/${m.getString("id")}/react", JSONObject().put("emoji", e)) }
                                }
                            },
                            selected = if (picked.isEmpty()) null else m.getString("id") in picked,
                            onSelect = { val mid = m.getString("id"); picked = if (mid in picked) picked - mid else picked + mid },
                            starred = m.getString("id") in starred,
                            extra = buildList {
                                val mid = m.getString("id")
                                add("تحديد" to { picked = setOf(mid) })
                                add((if (mid in starred) "إزالة النجمة" else "تمييز بنجمة") to {
                                    starred = toggleStar(prefs, id, m).map { it.getString("id") }.toSet()
                                })
                                add((if (pinned?.optString("id") == mid) "إلغاء التثبيت" else "تثبيت") to {
                                    scope.launch { attempt({ error = it }) { call(prefs, "/api/v2/messages/$mid/pin", JSONObject()) } }
                                    Unit
                                })
                                if (m.getBoolean("mine")) add("معلومات" to {
                                    scope.launch { attempt({ error = it }) { details = call(prefs, "/api/v2/messages/$mid/info").items() } }
                                    Unit
                                })
                            },
                            onForward = { forward = m.getString("id") },
                            onDelete = {
                                scope.launch {
                                    attempt({ error = it }) { call(prefs, "/api/v2/messages/${m.getString("id")}/delete", JSONObject()) }
                                }
                            }) { Attachment(prefs, it) }
                    }
                }
                queue.forEach {
                    Text("🕓 " + preview(it.getString("body")), Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(8.dp), color = Color.Gray)
                }
                if (error.isNotEmpty()) Text(error, color = Color.Red)
                if (editing != null) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("تعديل الرسالة", Modifier.weight(1f), color = Green)
                    Tool(Icons.Default.Close, "إلغاء التعديل", Color.Gray) { editing = null; draft = "" }
                }
                if (picked.isNotEmpty()) {
                    val chosen = messages.filter { it.getString("id") in picked }
                    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface), verticalAlignment = Alignment.CenterVertically) {
                        Text("${picked.size}", Modifier.weight(1f).padding(horizontal = 16.dp), color = Green)
                        TextButton({
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(chosen.joinToString("\n") { preview(it.getString("body")) }))
                            picked = emptySet()
                        }) { Text("نسخ") }
                        TextButton({ forward = chosen.joinToString(",") { it.getString("id") }; picked = emptySet() }) { Text("تحويل") }
                        if (chosen.all { it.getBoolean("mine") }) TextButton({
                            picked = emptySet()
                            scope.launch {
                                attempt({ error = it }) { chosen.forEach { call(prefs, "/api/v2/messages/${it.getString("id")}/delete", JSONObject()) } }
                            }
                        }) { Text("حذف", color = Color.Red) }
                        Tool(Icons.Default.Close, "إلغاء", Color.Gray) { picked = emptySet() }
                    }
                }
                reply?.let {
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("رد على: $it", Modifier.weight(1f), maxLines = 1, color = Green)
                        Tool(Icons.Default.Close, "إلغاء الرد", Color.Gray) { reply = null; clientId = UUID.randomUUID().toString() }
                    }
                }
                if (sending) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (recorder != null) {
                    var elapsed by remember { mutableIntStateOf(0) }
                    LaunchedEffect(Unit) { while (true) { delay(1000); elapsed += 1000 } }
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("● ${formatDuration(elapsed)}", Modifier.weight(1f), color = Color.Red)
                        TextButton({ stopRecording(false) }) { Text("إلغاء التسجيل", color = Color.Red) }
                    }
                }
                Row(Modifier.padding(6.dp), verticalAlignment = Alignment.Bottom) {
                    TextField(draft, {
                        draft = it.take(10000); clientId = UUID.randomUUID().toString()
                        val now = System.currentTimeMillis()
                        if (it.isNotEmpty() && now - lastTyping > 2500) {
                            lastTyping = now
                            scope.launch { attempt({}) { call(prefs, "/api/v2/chats/$id/typing", JSONObject()) } }
                        }
                    },
                        Modifier.weight(1f), placeholder = { Text("مراسلة") }, maxLines = 5, shape = RoundedCornerShape(26.dp),
                        leadingIcon = { Tool(Icons.Default.EmojiEmotions, "إيموجي", Color.Gray) { emoji = !emoji } },
                        trailingIcon = {
                            Row {
                                AttachButton({ picker.launch("*/*") }, { sendText(it) }, { error = it })
                                if (draft.isEmpty()) Tool(Icons.Default.PhotoCamera, "الكاميرا", Color.Gray) { takePhoto() }
                            }
                        },
                        colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surface, unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                    Box(Modifier.padding(start = 6.dp).size(52.dp).clip(CircleShape).background(Green).clickable { send() }, Alignment.Center) {
                        Icon(if (draft.isBlank() && recorder == null) Icons.Default.Mic else Icons.AutoMirrored.Filled.Send,
                            if (draft.isBlank()) "تسجيل صوتي" else "إرسال", tint = Color.White)
                    }
                }
                if (emoji) LazyVerticalGrid(GridCells.Adaptive(46.dp), Modifier.height(220.dp).background(MaterialTheme.colorScheme.surface)) {
                    items("😀 😁 😂 🤣 😊 😍 🥰 😘 😎 🤔 😴 😢 😭 😡 🥳 😇 🙄 😅 😉 🤝 👍 👎 👏 🙏 💪 👋 ✌️ 👌 ❤️ 💙 💔 🌹 🔥 ✨ 🎉 🎂 ☕ ⚽ 🚗 ✅".split(" ")) { e ->
                        Text(e, Modifier.clickable { draft += e; clientId = UUID.randomUUID().toString() }.padding(9.dp), fontSize = 24.sp)
                    }
                }
            }
        }
    }
}

fun preview(body: String): String {
    if (body.startsWith("↩") && body.contains(REPLY_MARK)) return preview(body.substringAfter(REPLY_MARK).trimStart())
    if (body.startsWith("📞|")) return "📞 مكالمة"
    val p = body.split("|", limit = 4)
    if (p.size < 4 || p[0] != "📎") return body
    return when { p[2].startsWith("image/") -> "📷 صورة"; p[3] == "voice.m4a" -> "🎤 رسالة صوتية"; else -> "📄 ${p[3]}" }
}

private fun shareUri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "com.lmline.app.files", file)

fun readAttachment(context: Context, uri: Uri): Triple<String, String, ByteArray> {
    val resolver = context.contentResolver
    var name = "file"
    var size = 0L
    resolver.query(uri, null, null, null, null)?.use {
        if (it.moveToFirst()) {
            val n = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val s = it.getColumnIndex(OpenableColumns.SIZE)
            if (n >= 0) name = it.getString(n) ?: name
            if (s >= 0) size = it.getLong(s)
        }
    }
    name = name.replace("|", "_").takeLast(80)
    val mime = resolver.getType(uri) ?: "application/octet-stream"
    if (mime.startsWith("image/") && mime != "image/gif") {
        val bitmap = if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val scale = minOf(1f, 1600f / maxOf(w, h))
                decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val options = BitmapFactory.Options().apply { inSampleSize = 4 }
            resolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, options)!! }
        }
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return Triple(name, "image/jpeg", out.toByteArray())
    }
    check(size <= 5_000_000) { "الملف أكبر من 5 ميغابايت" }
    return Triple(name, mime, resolver.openInputStream(uri)!!.use { it.readBytes() })
}

@Composable
private fun Attachment(prefs: SharedPreferences, body: String) {
    if (body.startsWith("📞|")) {
        val call = body.split("|")
        val handler = androidx.compose.ui.platform.LocalUriHandler.current
        val video = call.getOrNull(2) == "1"
        TextButton({ handler.openUri(prefs.getString("url", "")!!.trim().trimEnd('/') + "/call/${call[1]}?video=${if (video) 1 else 0}") }) {
            Text(if (video) "📹 مكالمة فيديو، انضم" else "📞 مكالمة صوتية، انضم")
        }
        return
    }
    val parts = body.split("|", limit = 4)
    if (parts.size < 4) { Text(body); return }
    val (_, fileId, mime, name) = parts
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var file by remember(fileId) { mutableStateOf<File?>(null) }
    var error by remember { mutableStateOf("") }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    DisposableEffect(fileId) { onDispose { player?.release() } }
    suspend fun fetch(): File {
        val target = File(context.cacheDir, fileId)
        if (!target.exists()) {
            val data = call(prefs, "/api/v2/files/$fileId").getString("data")
            withContext(Dispatchers.IO) { target.writeBytes(Base64.decode(data, Base64.DEFAULT)) }
        }
        file = target
        return target
    }
    fun open() = scope.launch {
        attempt({ error = it }) {
            val local = fetch()
            if (mime.startsWith("audio/")) {
                val current = player
                if (current != null) { current.release(); player = null }
                else { player = MediaPlayer().apply {
                    setDataSource(local.absolutePath)
                    setOnCompletionListener { it.release(); player = null }
                    prepare()
                    start()
                } }
            } else context.startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(shareUri(context, local), mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
    }
    if (mime.startsWith("audio/")) { VoiceBar(fileId) { fetch() }; return }
    if (mime.startsWith("image/")) {
        LaunchedEffect(fileId) { attempt({ error = it }) { fetch() } }
        val image = remember(file) { file?.let { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() } }
        var full by remember { mutableStateOf(false) }
        if (full && image != null) ImageViewer(image, { full = false }) { open() }
        if (image != null) Image(image, name, Modifier.widthIn(max = 260.dp).heightIn(max = 320.dp).clickable { full = true })
        else Text("📷 جارٍ التحميل…")
    } else TextButton({ open() }) {
        Text(if (name == "voice.m4a") (if (player == null) "▶  رسالة صوتية" else "⏹  إيقاف") else "📄 $name")
    }
    if (error.isNotEmpty()) Text(error, color = Color.Red, fontSize = 11.sp)
}
