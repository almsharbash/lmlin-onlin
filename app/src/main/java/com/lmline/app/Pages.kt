package com.lmline.app

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream

val avatars = mutableStateMapOf<String, ImageBitmap>()
val darkTheme = mutableStateOf(false)

fun saveCache(prefs: SharedPreferences, key: String, value: JSONObject) {
    if (prefs.contains("token")) prefs.edit().putString("cache_$key", value.toString()).apply()
}

fun cached(prefs: SharedPreferences, key: String): List<JSONObject> =
    runCatching { JSONObject(prefs.getString("cache_$key", "")!!).items() }.getOrDefault(emptyList())

fun clearCache(prefs: SharedPreferences) {
    val edit = prefs.edit()
    prefs.all.keys.filter { it.startsWith("cache_") }.forEach { edit.remove(it) }
    edit.apply()
    avatars.clear()
}

suspend fun loadUsers(prefs: SharedPreferences): JSONObject {
    val r = call(prefs, "/api/v2/users")
    r.items().forEach { u ->
        val data = u.optString("avatar")
        if (!u.isNull("avatar") && data.isNotEmpty()) runCatching {
            val bytes = Base64.decode(data, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { avatars[u.getString("username")] = it.asImageBitmap() }
        }
    }
    return r
}

@Composable
fun ContactsPage(prefs: SharedPreferences, back: () -> Unit, open: (Pair<String, String>) -> Unit) {
    var users by remember { mutableStateOf(cached(prefs, "users")) }
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    BackHandler(onBack = back)
    LaunchedEffect(Unit) {
        attempt({ error = it }) { val r = loadUsers(prefs); saveCache(prefs, "users", r); users = r.items() }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        Bar {
            Tool(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", onClick = back)
            Text("جهات الاتصال", color = Color.White, fontSize = 20.sp)
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(8.dp), placeholder = { Text("بحث") }, singleLine = true)
        if (error.isNotEmpty()) Text(error, Modifier.padding(8.dp), color = Color.Red)
        LazyColumn {
            items(users.filter { !it.optBoolean("me") &&
                (it.getString("username").contains(query, true) || it.getString("name").contains(query, true)) }) { u ->
                val username = u.getString("username")
                ListItem(
                    modifier = Modifier.clickable {
                        scope.launch {
                            attempt({ error = it }) {
                                val r = call(prefs, "/api/v2/chats", JSONObject().put("username", username))
                                open(r.getString("id") to username)
                            }
                        }
                    },
                    leadingContent = { Avatar(username) },
                    headlineContent = { Text(u.getString("name")) },
                    supportingContent = { Text(u.getString("about").ifEmpty { "@$username" }, maxLines = 1) }
                )
            }
        }
    }
}

@Composable
fun SettingsPage(prefs: SharedPreferences, back: () -> Unit, logout: () -> Unit) {
    var username by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var about by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    BackHandler(onBack = back)
    LaunchedEffect(Unit) {
        attempt({ status = it }) {
            loadUsers(prefs).items().first { it.optBoolean("me") }.let {
                username = it.getString("username"); name = it.getString("name"); about = it.getString("about")
            }
            loaded = true
        }
    }
    fun save(body: JSONObject) = scope.launch {
        attempt({ status = it.ifEmpty { "تم الحفظ" } }) {
            call(prefs, "/api/v2/me", body)
            loadUsers(prefs)
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            attempt({ status = it }) {
                val data = withContext(Dispatchers.IO) {
                    val bytes = readAttachment(context, uri).third
                    val full = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    val side = minOf(full.width, full.height)
                    val square = Bitmap.createBitmap(full, (full.width - side) / 2, (full.height - side) / 2, side, side)
                    val out = ByteArrayOutputStream()
                    Bitmap.createScaledBitmap(square, 200, 200, true).compress(Bitmap.CompressFormat.JPEG, 80, out)
                    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                }
                save(JSONObject().put("avatar", data))
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Bar {
            Tool(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", onClick = back)
            Text("الإعدادات", color = Color.White, fontSize = 20.sp)
        }
        Column(Modifier.navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            Box(Modifier.clickable(enabled = loaded) { picker.launch("image/*") }) { Avatar(username, 110) }
            TextButton({ picker.launch("image/*") }, enabled = loaded) { Text("تغيير الصورة") }
            Text("@$username", color = Color.Gray)
            OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("الاسم") }, singleLine = true)
            OutlinedTextField(about, { about = it.take(280) }, Modifier.fillMaxWidth(), label = { Text("النبذة") })
            Button({ save(JSONObject().put("name", name).put("about", about)) }, Modifier.fillMaxWidth(), enabled = loaded) { Text("حفظ") }
            if (status.isNotEmpty()) Text(status, color = Green)
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("الوضع الداكن", Modifier.padding(end = 12.dp))
                Switch(darkTheme.value, { darkTheme.value = it; prefs.edit().putBoolean("dark", it).apply() })
            }
            Button({ scope.launch { attempt({ status = it }) { shareInvite(context, prefs) } } }, Modifier.fillMaxWidth()) { Text("دعوة صديق") }
            OutlinedButton({ scope.launch { attempt({ status = it }) { shareApp(context) } } }, Modifier.fillMaxWidth()) { Text("مشاركة التطبيق") }
            PinSetting(prefs)
            var old by remember { mutableStateOf("") }
            var next by remember { mutableStateOf("") }
            val hidden = androidx.compose.ui.text.input.PasswordVisualTransformation()
            OutlinedTextField(old, { old = it }, Modifier.fillMaxWidth(), label = { Text("كلمة المرور الحالية") }, visualTransformation = hidden, singleLine = true)
            OutlinedTextField(next, { next = it }, Modifier.fillMaxWidth(), label = { Text("كلمة المرور الجديدة") }, visualTransformation = hidden, singleLine = true)
            TextButton({
                scope.launch {
                    attempt({ status = it.ifEmpty { "تم تغيير كلمة المرور" } }) {
                        call(prefs, "/api/v2/password", JSONObject().put("old", old).put("next", next))
                        old = ""; next = ""
                    }
                }
            }, enabled = old.isNotEmpty() && next.length >= 8) { Text("تغيير كلمة المرور") }
            TextButton({
                context.cacheDir.listFiles()?.forEach { it.delete() }
                clearCache(prefs)
                status = "تم مسح البيانات المؤقتة"
            }) { Text("مسح البيانات المؤقتة") }
            TextButton(logout) { Text("تسجيل الخروج", color = Color.Red) }
        }
    }
}
