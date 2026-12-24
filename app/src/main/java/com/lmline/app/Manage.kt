package com.lmline.app

import android.app.Activity
import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.security.MessageDigest

val appLocked = mutableStateOf(false)

fun pinHash(pin: String) = MessageDigest.getInstance("SHA-256").digest("lmline:$pin".toByteArray()).joinToString("") { "%02x".format(it) }

@Composable
private fun PinField(value: String, change: (String) -> Unit) {
    OutlinedTextField(value, { change(it.filter(Char::isDigit).take(8)) }, label = { Text("الرمز (4 أرقام أو أكثر)") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
}

@Composable
fun LockScreen(prefs: SharedPreferences, forgot: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val activity = LocalContext.current as Activity
    BackHandler { activity.moveTaskToBack(true) }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.padding(32.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Text("LM Line مقفل", fontSize = 24.sp, color = Green)
            PinField(pin) { pin = it; wrong = false }
            Button({ if (pinHash(pin) == prefs.getString("pin", null)) { appLocked.value = false } else { wrong = true; pin = "" } }) { Text("فتح") }
            if (wrong) Text("رمز خاطئ", color = Color.Red)
            TextButton(forgot) { Text("نسيت الرمز؟ تسجيل الخروج") }
        }
    }
}

@Composable
fun PinSetting(prefs: SharedPreferences) {
    var enabled by remember { mutableStateOf(prefs.contains("pin")) }
    var pin by remember { mutableStateOf("") }
    if (enabled) TextButton({ prefs.edit().remove("pin").apply(); enabled = false }) { Text("إلغاء قفل التطبيق") }
    else Column(horizontalAlignment = Alignment.CenterHorizontally) {
        PinField(pin) { pin = it }
        TextButton({ prefs.edit().putString("pin", pinHash(pin)).apply(); pin = ""; enabled = true },
            enabled = pin.length >= 4) { Text("تفعيل قفل التطبيق") }
    }
}

@Composable
fun GroupInfoDialog(prefs: SharedPreferences, id: String, close: () -> Unit, left: () -> Unit) {
    var members by remember { mutableStateOf(emptyList<JSONObject>()) }
    var admin by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(reload) {
        attempt({ error = it }) {
            val r = call(prefs, "/api/v2/chats/$id/info")
            members = r.items(); admin = r.getBoolean("admin")
        }
    }
    fun change(path: String, body: JSONObject, after: () -> Unit) = scope.launch {
        attempt({ error = it }) { call(prefs, "/api/v2/chats/$id/$path", body); after() }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("أعضاء المجموعة (${members.size})") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                members.forEach { m ->
                    val user = m.getString("username")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(user, 36)
                        Text(user + if (m.getBoolean("admin")) " (المشرف)" else "", Modifier.weight(1f).padding(8.dp))
                        if (admin && !m.getBoolean("admin"))
                            TextButton({ change("remove", JSONObject().put("username", user)) { reload++ } }) { Text("إزالة", color = Color.Red) }
                    }
                }
                if (admin) {
                    OutlinedTextField(name, { name = it }, label = { Text("إضافة عضو باسم المستخدم") }, singleLine = true)
                    TextButton({ change("add", JSONObject().put("username", name)) { name = ""; reload++ } }, enabled = name.isNotBlank()) { Text("إضافة") }
                }
                if (error.isNotEmpty()) Text(error, color = Color.Red)
            }
        },
        confirmButton = { TextButton(close) { Text("إغلاق") } },
        dismissButton = { TextButton({ change("remove", JSONObject()) { left() } }) { Text("مغادرة المجموعة", color = Color.Red) } }
    )
}
